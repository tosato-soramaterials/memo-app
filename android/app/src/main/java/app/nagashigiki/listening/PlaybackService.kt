package app.nagashigiki.listening

import android.app.PendingIntent
import android.content.Context
import android.media.AudioManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors

/** いま流しているものの状態（ウィジェットと画面が読む） */
object NowPlaying {
    @Volatile var title: String = ""
    @Volatile var show: String = ""
    @Volatile var playing = false
    @Volatile var active = false
    @Volatile var limitSec = 0L
    @Volatile var usedSec = 0.0
    @Volatile var status = ""
    val remainingSec get() = if (limitSec > 0) maxOf(0L, limitSec - usedSec.toLong()) else 0L
}

/**
 * 再生の本体。画面を消しても、ほかのアプリを開いていても動き続け、
 * イヤホン・ロック画面・通知・ウィジェットからの 再生／停止／次へ／前へ を受ける。
 */
class PlaybackService : MediaSessionService() {
    private lateinit var exo: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var store: Store
    private lateinit var chooser: Chooser
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var channel = "mix"
    private var cur: Episode? = null
    private val played = HashSet<String>()
    private val hist = ArrayDeque<Pair<Episode, Long>>()
    private var errors = 0
    private var lastTick = 0L
    private var lastSave = 0L
    private var finishing = false
    private var retriedKey: String? = null
    private var focusLostAt = 0L
    private lateinit var audio: AudioManager

    override fun onCreate() {
        super.onCreate()
        store = Store(this); chooser = Chooser(store)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        exo = ExoPlayer.Builder(this)
            // 電車などで通信が一瞬切れても、すぐ諦めずに読み直す
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(10)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true) // イヤホンを外したら止める
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(30_000)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo.setPlaybackSpeed(store.speed)
        exo.addListener(listener)

        // 次へ・前へは「次の1本を選ぶ／直前の1本に戻る」に置き換える
        val player = object : ForwardingPlayer(exo) {
            override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
                .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_PLAY_PAUSE).build()
            override fun isCommandAvailable(command: Int) = availableCommands.contains(command)
            override fun seekToNext() = next()
            override fun seekToNextMediaItem() = next()
            override fun seekToPrevious() = prev()
            override fun seekToPreviousMediaItem() = prev()
            override fun play() {
                // アプリが終了した後に再生ボタンを押したら、最後に聴いていた回の続きから
                if (exo.mediaItemCount == 0) { if (!resumeLast()) startSession(store.channel, store.minutes); return }
                // 時間切れで止まった後に再生したら、時間指定なしで続ける
                if (!NowPlaying.active) { NowPlaying.active = true; NowPlaying.limitSec = 0; NowPlaying.usedSec = 0.0 }
                exo.volume = 1f
                super.play()
            }
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setCallback(callback).setSessionActivity(open).build()
        main.post(ticker)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // アプリを履歴から消しても、再生中なら続ける。止まっていれば終了
        if (!exo.playWhenReady || exo.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        savePos()
        main.removeCallbacksAndMessages(null)
        NowPlaying.playing = false; NowPlaying.active = false
        ListenWidget.refreshAll(this)
        session.release(); exo.release(); io.shutdown()
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_START, Bundle.EMPTY)).add(SessionCommand(CMD_STOP, Bundle.EMPTY))
                .add(SessionCommand(CMD_SPEED, Bundle.EMPTY)).add(SessionCommand(CMD_REFRESH, Bundle.EMPTY)).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_START -> startSession(args.getString("channel") ?: store.channel, args.getInt("minutes", store.minutes))
                CMD_STOP -> stopSession()
                CMD_SPEED -> { store.speed = args.getFloat("speed", 1f); exo.setPlaybackSpeed(store.speed) }
                CMD_REFRESH -> refresh(true) {}
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // 通知を消した後に、システムの「最近のメディア」から再開されたとき
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val e = store.lastKey?.let { k -> store.allEpisodes().firstOrNull { it.key == k } }
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException())
            cur = e; NowPlaying.active = true; NowPlaying.limitSec = 0; NowPlaying.usedSec = 0.0
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(item(e)), 0, store.progress(e.key).pos * 1000))
        }
    }

    // ほかのアプリが音の優先権を取って止まったとき、そのアプリが実際に音を出していなければ自動で再開する
    // （動画アプリを開いただけ、などで止まらないように）。イヤホンを外して止まったときは再開しない
    private val focusWatch = object : Runnable {
        override fun run() {
            if (focusLostAt == 0L || exo.playWhenReady) { focusLostAt = 0; return }
            if (SystemClock.elapsedRealtime() - focusLostAt > 15 * 60_000) { focusLostAt = 0; return }
            if (!audio.isMusicActive && audio.mode == AudioManager.MODE_NORMAL) { focusLostAt = 0; exo.play(); return }
            main.postDelayed(this, 3000)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && NowPlaying.active) {
                focusLostAt = SystemClock.elapsedRealtime(); main.removeCallbacks(focusWatch); main.postDelayed(focusWatch, 3000)
            } else if (playWhenReady || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                focusLostAt = 0
            }
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                cur?.let { val p = store.progress(it.key); p.done = true; p.pos = 0; store.saveProgress(it.key, p) }
                if (NowPlaying.active && (NowPlaying.limitSec == 0L || NowPlaying.remainingSec > 20)) next() else finish()
            }
            if (state == Player.STATE_READY) {
                errors = 0
                cur?.let { e -> if (exo.duration > 0) { e.dur = exo.duration / 1000; val p = store.progress(e.key); p.dur = e.dur; store.saveProgress(e.key, p) } }
            }
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            NowPlaying.playing = isPlaying
            if (!isPlaying) savePos()
            ListenWidget.refreshAll(this@PlaybackService)
        }
        override fun onPlayerError(error: PlaybackException) {
            val e = cur
            if (e != null && retriedKey != e.key && error.errorCode in 2000..2999) {
                retriedKey = e.key; savePos()
                toast("通信が途切れました。読み直します")
                main.postDelayed({ playEp(e, store.progress(e.key).pos, true) }, 3000)
                return
            }
            errors++
            if (errors > 3) { toast("再生できない音源が続いたので止めました"); stopSession(); return }
            toast("この音源は再生できませんでした。次へ進みます")
            main.postDelayed({ next() }, 800)
        }
    }

    // 1秒ごと: 聴いた時間を数え、時間が来たら止める（実時間の差分で数える）
    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastTick == 0L) 0.0 else minOf(5.0, (now - lastTick) / 1000.0)
            lastTick = now
            if (exo.isPlaying && NowPlaying.active) {
                NowPlaying.usedSec += dt
                store.addListened(Math.round(dt))
                if (now - lastSave > 5000) { lastSave = now; savePos() }
                if (NowPlaying.limitSec > 0 && NowPlaying.usedSec >= NowPlaying.limitSec && !finishing) finish()
            }
            main.postDelayed(this, 1000)
        }
    }

    // ---------- セッション ----------
    fun startSession(ch: String, minutes: Int) {
        channel = ch; store.channel = ch; store.minutes = minutes
        NowPlaying.active = true; NowPlaying.limitSec = minutes * 60L; NowPlaying.usedSec = 0.0
        played.clear(); errors = 0; finishing = false
        if (chooser.pool(ch).isEmpty()) {
            NowPlaying.status = "番組を読み込んでいます…"; ListenWidget.refreshAll(this)
            refresh(false) { if (chooser.pool(ch).isEmpty()) { toast("音源を読み込めませんでした。通信を確認してください"); NowPlaying.active = false } else next() }
        } else {
            next()
            refresh(false) {} // 古い番組は裏で更新
        }
    }

    private fun refresh(force: Boolean, then: () -> Unit) {
        io.execute {
            store.refresh(force) { d, n -> NowPlaying.status = if (d < n) "番組を更新中 $d/$n" else "" }
            NowPlaying.status = ""
            main.post { then(); ListenWidget.refreshAll(this) }
        }
    }

    private fun remaining() = NowPlaying.remainingSec

    private fun resumeLast(): Boolean {
        val e = store.lastKey?.let { k -> store.allEpisodes().firstOrNull { it.key == k } } ?: return false
        if (store.progress(e.key).done) return false
        channel = store.channel
        NowPlaying.active = true; NowPlaying.limitSec = 0; NowPlaying.usedSec = 0.0
        playEp(e, store.progress(e.key).pos, true)
        return true
    }

    fun next() {
        savePos()
        val e = chooser.choose(channel, remaining(), played)
        if (e == null) {
            toast(if (channel == "digest") "今日のニュースはすべて聴き終えました" else "この条件の音源はすべて聴き終えました")
            stopSession(); return
        }
        playEp(e, null, false)
    }

    fun prev() {
        val h = hist.removeLastOrNull()
        if (h == null) { exo.seekTo(maxOf(0, exo.currentPosition - 15_000)); return }
        playEp(h.first, h.second, true)
    }

    private fun playEp(e: Episode, at: Long?, fromPrev: Boolean) {
        savePos()
        cur?.let { c -> if (!fromPrev && c.key != e.key) { hist.addLast(c to exo.currentPosition / 1000); if (hist.size > 20) hist.removeFirst() } }
        if (!NowPlaying.active) { NowPlaying.active = true; NowPlaying.limitSec = 0; NowPlaying.usedSec = 0.0 }
        cur = e; played.add(e.key); store.lastKey = e.key
        val p = store.progress(e.key); p.last = System.currentTimeMillis(); store.saveProgress(e.key, p)
        val pos = at ?: chooser.startPos(e, remaining(), channel)
        NowPlaying.title = e.title; NowPlaying.show = chooser.label(e)
        exo.volume = 1f
        exo.setMediaItem(item(e), pos * 1000)
        exo.prepare()
        exo.playWhenReady = true
        ListenWidget.refreshAll(this)
    }

    private fun item(e: Episode) = MediaItem.Builder().setMediaId(e.key).setUri(e.audio)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(e.title).setArtist(chooser.label(e)).setAlbumTitle("英語流し聞き").build())
        .build().also { NowPlaying.title = e.title; NowPlaying.show = chooser.label(e) }

    private fun savePos() {
        val e = cur ?: return
        val t = exo.currentPosition / 1000
        if (t <= 0) return
        val p = store.progress(e.key); p.pos = t
        val d = if (exo.duration > 0) exo.duration / 1000 else e.dur
        if (d > 0 && t > d - 45) p.done = true
        store.saveProgress(e.key, p)
    }

    /** 時間が来たら 3 秒かけて音を小さくして止める。続きは次回この位置から */
    private fun finish() {
        if (finishing) return
        finishing = true
        var n = 0
        main.post(object : Runnable {
            override fun run() {
                n++; exo.volume = maxOf(0f, 1f - n / 12f)
                if (n < 12) { main.postDelayed(this, 250); return }
                exo.pause(); exo.volume = 1f; savePos()
                NowPlaying.active = false; finishing = false
                toast("${Catalog.timeLabel((NowPlaying.limitSec / 60).toInt())}聴きました。おつかれさまでした")
                ListenWidget.refreshAll(this@PlaybackService)
            }
        })
    }

    fun stopSession() {
        savePos()
        exo.stop(); exo.clearMediaItems()
        NowPlaying.active = false; NowPlaying.playing = false; NowPlaying.title = ""; NowPlaying.show = ""
        ListenWidget.refreshAll(this)
    }

    private fun toast(msg: String) = main.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }

    companion object {
        const val CMD_START = "start"
        const val CMD_STOP = "stop"
        const val CMD_SPEED = "speed"
        const val CMD_REFRESH = "refresh"
    }
}
