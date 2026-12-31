package app.nagashigiki.listening

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var chooser: Chooser
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())
    private val speeds = floatArrayOf(0.8f, 0.9f, 1f, 1.1f, 1.25f, 1.5f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this); chooser = Chooser(store)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        askBatteryExemption()
        renderChips()
        findViewById<Button>(R.id.bStart).setOnClickListener {
            send(PlaybackService.CMD_START, Bundle().apply { putString("channel", store.channel); putInt("minutes", store.minutes) })
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("dirty", false).apply()
        }
        findViewById<ImageButton>(R.id.bPlay).setOnClickListener { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
        findViewById<ImageButton>(R.id.bNext).setOnClickListener { controller?.seekToNext() }
        findViewById<ImageButton>(R.id.bPrev).setOnClickListener { controller?.seekToPrevious() }
        findViewById<Button>(R.id.bBack).setOnClickListener { controller?.seekBack() }
        findViewById<Button>(R.id.bFwd).setOnClickListener { controller?.seekForward() }
        findViewById<Button>(R.id.bStop).setOnClickListener { send(PlaybackService.CMD_STOP, Bundle.EMPTY) }
        findViewById<Button>(R.id.bMore).setOnClickListener { if (NowPlaying.limitSec > 0) NowPlaying.limitSec += 300 }
        val bSpeed = findViewById<Button>(R.id.bSpeed)
        bSpeed.text = "${store.speed}×"
        bSpeed.setOnClickListener {
            val i = speeds.indexOfFirst { it == store.speed }
            val s = speeds[(i + 1) % speeds.size]; store.speed = s; bSpeed.text = "${s}×"
            send(PlaybackService.CMD_SPEED, Bundle().apply { putFloat("speed", s) })
        }
        findViewById<Button>(R.id.bRefresh).setOnClickListener { send(PlaybackService.CMD_REFRESH, Bundle.EMPTY) }
        findViewById<Button>(R.id.bWeb).setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://keen-axolotl-fc7dcc.netlify.app/listening/"))) }
        val kw = findViewById<EditText>(R.id.kw)
        kw.setText(store.keywords)
        kw.setOnFocusChangeListener { _, has -> if (!has) { store.keywords = kw.text.toString(); renderPool() } }
    }

    override fun onStart() {
        super.onStart()
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        future = f
        f.addListener({
            controller = runCatching { f.get() }.getOrNull()
            controller?.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = renderNow()
            })
            renderNow()
        }, ContextCompat.getMainExecutor(this))
        main.post(ticker)
    }

    override fun onStop() {
        main.removeCallbacks(ticker)
        store.keywords = findViewById<EditText>(R.id.kw).text.toString()
        future?.let { MediaController.releaseFuture(it) }; controller = null
        super.onStop()
    }

    private val ticker = object : Runnable {
        override fun run() { renderNow(); main.postDelayed(this, 1000) }
    }

    private fun send(cmd: String, args: Bundle) {
        val c = controller ?: return
        c.sendCustomCommand(SessionCommand(cmd, Bundle.EMPTY), args)
        main.postDelayed({ renderNow() }, 300)
    }

    private fun renderChips() {
        fill(R.id.gChannel, Catalog.CHANNELS.map { it.key to it.value }, { it == store.channel }) { store.channel = it; renderChips() }
        fill(R.id.gTime, Catalog.TIMES.map { it.toString() to Catalog.timeLabel(it) }, { it.toInt() == store.minutes }) { store.minutes = it.toInt(); renderChips() }
        fill(R.id.gLevel, Catalog.LEVELS.map { it.key.toString() to it.value }, { it.toInt() in store.levels }) {
            val l = store.levels.toMutableSet(); val v = it.toInt(); if (v in l && l.size > 1) l.remove(v) else l.add(v); store.levels = l; renderChips()
        }
        fill(R.id.gTopic, Catalog.TOPICS.map { it.key to it.value }, { it in store.topics }) {
            val t = store.topics.toMutableSet(); if (it in t && t.size > 1) t.remove(it) else t.add(it); store.topics = t; renderChips()
        }
        val ch = store.channel
        findViewById<View>(R.id.lvBox).visibility = if (ch == "mix") View.VISIBLE else View.GONE
        findViewById<View>(R.id.topicBox).visibility = if (ch == "digest") View.GONE else View.VISIBLE
        findViewById<View>(R.id.kwBox).visibility = if (ch == "related") View.VISIBLE else View.GONE
        findViewById<Button>(R.id.bStart).text = (if (store.minutes > 0) Catalog.timeLabel(store.minutes) else "時間指定なしで") +
            mapOf("mix" to "ランダムで聴く", "digest" to "ニュースまとめを聴く", "related" to "関連ニュースを聴く")[ch]
        renderPool()
        ListenWidget.refreshAll(this)
    }

    private fun renderPool() {
        val p = chooser.pool()
        val left = p.count { !store.progress(it.key).done }
        findViewById<TextView>(R.id.pool).text = if (p.isEmpty()) "音源がまだありません。▶ を押すと番組を読み込みます" else "対象 ${left}本"
    }

    private fun fill(id: Int, items: List<Pair<String, String>>, on: (String) -> Boolean, click: (String) -> Unit) {
        val g = findViewById<ChipGroup>(id); g.removeAllViews()
        for ((k, label) in items) g.addView(Chip(this).apply {
            text = label; isCheckable = true; isChecked = on(k); setOnClickListener { click(k) }
        })
    }

    private fun renderNow() {
        val c = controller
        val has = c != null && c.mediaItemCount > 0
        findViewById<View>(R.id.nowCard).visibility = if (has) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.today).text = "今日 ${store.todaySeconds() / 60}分 聴きました"
        findViewById<TextView>(R.id.status).text = NowPlaying.status
        if (!has) return
        c!!
        findViewById<TextView>(R.id.nTitle).text = c.mediaMetadata.title ?: ""
        findViewById<TextView>(R.id.nShow).text = c.mediaMetadata.artist ?: ""
        val pos = c.currentPosition / 1000; val dur = if (c.duration > 0) c.duration / 1000 else 0
        findViewById<TextView>(R.id.nPos).text = "${fmt(pos)} / ${if (dur > 0) fmt(dur) else "--:--"}"
        findViewById<TextView>(R.id.nLeft).text = when {
            !NowPlaying.active -> "停止中（▶ で続きから）"
            NowPlaying.limitSec > 0 -> "残り ${fmt(NowPlaying.remainingSec)}"
            else -> "時間指定なし"
        }
        findViewById<ImageButton>(R.id.bPlay).setImageResource(if (c.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
    }

    /** 電池の最適化の対象外にしてもらう（機種によっては、裏で再生中のアプリも止められるため） */
    private fun askBatteryExemption() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.getBoolean("askedBattery", false)) return
        prefs.edit().putBoolean("askedBattery", true).apply()
        runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
    }

    private fun fmt(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
