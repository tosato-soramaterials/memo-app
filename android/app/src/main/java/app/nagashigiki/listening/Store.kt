package app.nagashigiki.listening

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Episode(
    val src: String, val id: String, val title: String, val audio: String,
    var dur: Long, val date: Long, val desc: String,
) { val key get() = "$src|$id" }

data class Progress(var pos: Long = 0, var done: Boolean = false, var last: Long = 0, var dur: Long = 0)

/** 設定・聴いた位置・番組データの保存と取得。番組データは Web 版と同じ中継（/api/feed）から取る */
class Store(ctx: Context) {
    private val app = ctx.applicationContext
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val progPrefs = app.getSharedPreferences("progress", Context.MODE_PRIVATE)
    private val logPrefs = app.getSharedPreferences("log", Context.MODE_PRIVATE)

    var channel: String
        get() = prefs.getString("channel", "mix")!!
        set(v) = prefs.edit().putString("channel", v).apply()
    var minutes: Int
        get() = prefs.getInt("minutes", 5)
        set(v) = prefs.edit().putInt("minutes", v).apply()
    var topics: Set<String>
        get() = prefs.getStringSet("topics", Catalog.TOPICS.keys)!!.toSet()
        set(v) = prefs.edit().putStringSet("topics", v).apply()
    var levels: Set<Int>
        get() = prefs.getStringSet("levels", setOf("1", "2"))!!.map { it.toInt() }.toSet()
        set(v) = prefs.edit().putStringSet("levels", v.map { it.toString() }.toSet()).apply()
    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(v) = prefs.edit().putFloat("speed", v).apply()
    var keywords: String
        get() = prefs.getString("keywords", "")!!
        set(v) = prefs.edit().putString("keywords", v).apply()
    var lastKey: String?
        get() = prefs.getString("lastKey", null)
        set(v) = prefs.edit().putString("lastKey", v).apply()

    fun progress(key: String): Progress {
        val s = progPrefs.getString(key, null) ?: return Progress()
        val p = s.split('|')
        return Progress(p[0].toLong(), p[1] == "1", p[2].toLong(), p.getOrNull(3)?.toLong() ?: 0)
    }
    fun saveProgress(key: String, p: Progress) =
        progPrefs.edit().putString(key, "${p.pos}|${if (p.done) 1 else 0}|${p.last}|${p.dur}").apply()

    fun addListened(sec: Long) {
        val d = today(); logPrefs.edit().putLong(d, logPrefs.getLong(d, 0) + sec).apply()
    }
    fun todaySeconds() = logPrefs.getLong(today(), 0)
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    // ---- 番組データ ----
    private val cache = HashMap<String, List<Episode>>()
    private fun file(id: String) = File(app.filesDir, "eps_$id.json")
    fun fetchedAt(id: String) = prefs.getLong("fetched_$id", 0)

    fun episodes(id: String): List<Episode> = cache.getOrPut(id) {
        val f = file(id); if (!f.exists()) emptyList() else runCatching { parse(id, f.readText()) }.getOrDefault(emptyList())
    }

    fun allEpisodes() = Catalog.SOURCES.flatMap { episodes(it.id) }

    /** 6時間以上たった番組を取り直す（バックグラウンドスレッドで呼ぶ）。戻り値は失敗した番組数 */
    fun refresh(force: Boolean = false, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val todo = Catalog.SOURCES.filter { force || System.currentTimeMillis() - fetchedAt(it.id) > 6 * 3600_000L || episodes(it.id).isEmpty() }
        var done = 0; var failed = 0
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        todo.map { s ->
            pool.submit {
                try {
                    val text = get("$API?url=" + URLEncoder.encode(s.feed, "UTF-8"))
                    val list = parse(s.id, text)
                    if (list.isNotEmpty()) {
                        file(s.id).writeText(text)
                        synchronized(cache) { cache[s.id] = list }
                        prefs.edit().putLong("fetched_${s.id}", System.currentTimeMillis()).apply()
                    }
                } catch (e: Exception) { synchronized(this) { failed++ } }
                synchronized(this) { done++; onProgress(done, todo.size) }
            }
        }.forEach { runCatching { it.get() } }
        pool.shutdown()
        return failed
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    private fun parse(id: String, text: String): List<Episode> {
        val items = JSONObject(text).optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val o = items.getJSONObject(i)
            val audio = o.optString("audio")
            if (audio.isEmpty()) null else Episode(id, o.optString("id"), o.optString("title"), audio,
                o.optLong("dur"), o.optLong("date"), o.optString("desc"))
        }
    }

    companion object {
        const val API = "https://keen-axolotl-fc7dcc.netlify.app/api/feed"
    }
}
