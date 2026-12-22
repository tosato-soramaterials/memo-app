package app.nagashigiki.listening

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/**
 * ウィジェットのボタンから呼ばれる見えない画面。画面がある間はバックグラウンド制限を受けないので、
 * ここから再生サービスに命令して、再生が始まったら閉じる。
 */
class WidgetActionActivity : Activity() {
    private var future: ListenableFuture<MediaController>? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val a = intent.getStringExtra("a") ?: return finish()
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener finish()
            val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
            val store = Store(this)
            when (a) {
                "toggle" -> when {
                    c.isPlaying -> { c.pause(); return@addListener done() }
                    c.mediaItemCount == 0 || prefs.getBoolean("dirty", false) -> {
                        prefs.edit().putBoolean("dirty", false).apply()
                        c.sendCustomCommand(SessionCommand(PlaybackService.CMD_START, Bundle.EMPTY),
                            Bundle().apply { putString("channel", store.channel); putInt("minutes", store.minutes) })
                    }
                    else -> c.play()
                }
                "next" -> c.seekToNext()
                "prev" -> c.seekToPrevious()
                "stop" -> { c.sendCustomCommand(SessionCommand(PlaybackService.CMD_STOP, Bundle.EMPTY), Bundle.EMPTY); return@addListener done() }
            }
            // 再生が始まるまで（最大 8 秒）待ってから閉じる
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) done() }
            })
            main.postDelayed({ done() }, 8000)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun done() { if (!isFinishing) { finish(); overridePendingTransition(0, 0) } }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        future?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}
