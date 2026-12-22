package app.nagashigiki.listening

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** ホーム画面ウィジェット: チャンネル・時間の切り替えと、前へ／再生・一時停止／次へ／停止 */
class ListenWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refreshAll(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val store = Store(context)
        when (intent.action) {
            ACTION_CHANNEL -> {
                val keys = Catalog.CHANNELS.keys.toList()
                store.channel = keys[(keys.indexOf(store.channel) + 1) % keys.size]; markDirty(context)
            }
            ACTION_TIME -> {
                val t = Catalog.TIMES
                store.minutes = t[(t.indexOf(store.minutes) + 1).mod(t.size)]; markDirty(context)
            }
            else -> return
        }
        refreshAll(context)
    }

    companion object {
        const val ACTION_CHANNEL = "app.nagashigiki.listening.CHANNEL"
        const val ACTION_TIME = "app.nagashigiki.listening.TIME"

        /** ウィジェットでチャンネルや時間を変えたら、次の ▶ で新しい条件から始める */
        fun markDirty(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("dirty", true).apply()

        fun refreshAll(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, ListenWidget::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, views(ctx))
        }

        private fun views(ctx: Context): RemoteViews {
            val s = Store(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val np = NowPlaying
            v.setTextViewText(R.id.wTitle, if (np.title.isNotEmpty()) np.title else "▶ で ${Catalog.CHANNELS[s.channel]} を再生")
            val sub = when {
                np.status.isNotEmpty() -> np.status
                np.title.isEmpty() -> "今日 ${s.todaySeconds() / 60}分 聴きました"
                np.active && np.limitSec > 0 -> "${np.show} ・ 残り${(np.remainingSec + 59) / 60}分"
                else -> np.show
            }
            v.setTextViewText(R.id.wSub, sub)
            v.setTextViewText(R.id.wChannel, "${Catalog.CHANNELS[s.channel]} ▾")
            v.setTextViewText(R.id.wTime, "${Catalog.timeLabel(s.minutes)} ▾")
            v.setImageViewResource(R.id.wPlay, if (np.playing) R.drawable.ic_pause else R.drawable.ic_play)
            v.setOnClickPendingIntent(R.id.wChannel, broadcast(ctx, ACTION_CHANNEL, 1))
            v.setOnClickPendingIntent(R.id.wTime, broadcast(ctx, ACTION_TIME, 2))
            v.setOnClickPendingIntent(R.id.wPlay, action(ctx, "toggle", 3))
            v.setOnClickPendingIntent(R.id.wNext, action(ctx, "next", 4))
            v.setOnClickPendingIntent(R.id.wPrev, action(ctx, "prev", 5))
            v.setOnClickPendingIntent(R.id.wStop, action(ctx, "stop", 6))
            v.setOnClickPendingIntent(R.id.wTitle, PendingIntent.getActivity(ctx, 7, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }

        private fun broadcast(ctx: Context, a: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, ListenWidget::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun action(ctx: Context, a: String, code: Int) = PendingIntent.getActivity(ctx, code,
            Intent(ctx, WidgetActionActivity::class.java).putExtra("a", a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
