package app.nagashigiki.listening

import android.content.Context
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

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
                    // 番組の RSS をスマホから直接読む（Web 版の中継サーバーには頼らない）
                    val text = toJson(readRss(s.feed))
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

    private class Item(val id: String, val title: String, val audio: String, val dur: Long, val date: Long, val desc: String)

    /** RSS を読み、新しい回 60 本＋全期間から均等に過去回 60 本を返す */
    private fun readRss(feed: String): List<Item> {
        var url = feed
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Nagashigiki/1.0")
            try {
                val code = c.responseCode
                if (code in 300..399) { url = URL(URL(url), c.getHeaderField("Location")).toString(); return@repeat }
                if (code !in 200..299) throw RuntimeException("HTTP $code")
                return pick(c.inputStream.use { parseRss(it) })
            } finally { c.disconnect() }
        }
        throw RuntimeException("リダイレクトが多すぎます")
    }

    private fun parseRss(input: java.io.InputStream): List<Item> {
        val x = Xml.newPullParser()
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        x.setInput(input, null)
        val out = ArrayList<Item>()
        var inItem = false
        var title = ""; var guid = ""; var audio = ""; var type = ""; var dur = ""; var date = ""; var desc = ""
        while (x.next() != XmlPullParser.END_DOCUMENT) {
            if (x.eventType == XmlPullParser.START_TAG) {
                when (x.name) {
                    "item" -> { inItem = true; title = ""; guid = ""; audio = ""; type = ""; dur = ""; date = ""; desc = "" }
                    "enclosure" -> if (inItem) { audio = x.getAttributeValue(null, "url") ?: ""; type = x.getAttributeValue(null, "type") ?: "" }
                    "title" -> if (inItem) title = text(x)
                    "guid" -> if (inItem) guid = text(x)
                    "itunes:duration" -> if (inItem) dur = text(x)
                    "pubDate" -> if (inItem) date = text(x)
                    "description", "itunes:summary" -> if (inItem && desc.isEmpty()) desc = text(x)
                }
            } else if (x.eventType == XmlPullParser.END_TAG && x.name == "item") {
                inItem = false
                if (audio.isNotEmpty() && (type.isEmpty() || Regex("audio|mpeg|mp4|m4a|octet", RegexOption.IGNORE_CASE).containsMatchIn(type)))
                    out.add(Item(guid.ifEmpty { audio }, plain(title, 200), audio, seconds(dur), parseDate(date), plain(desc, 400)))
            }
        }
        return out
    }

    private fun text(x: XmlPullParser): String = runCatching { x.nextText() }.getOrDefault("").trim()

    private fun plain(s: String, max: Int): String {
        val t = android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        return if (t.length > max) t.take(max) + "…" else t
    }

    private fun seconds(d: String): Long {
        if (d.isEmpty()) return 0
        d.toDoubleOrNull()?.let { return it.toLong() }
        return d.split(':').fold(0L) { a, b -> a * 60 + (b.trim().toLongOrNull() ?: 0) }
    }

    private val dateFormats = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm Z")
    private fun parseDate(s: String): Long {
        for (f in dateFormats) runCatching { return java.text.SimpleDateFormat(f, java.util.Locale.US).parse(s)!!.time }
        return 0
    }

    private fun pick(items: List<Item>, recent: Int = 60, older: Int = 60): List<Item> {
        val l = items.sortedByDescending { it.date }
        if (l.size <= recent + older) return l
        val rest = l.drop(recent); val step = rest.size.toDouble() / older
        return l.take(recent) + (0 until older).map { rest[(it * step).toInt()] }
    }

    private fun toJson(items: List<Item>): String {
        val a = JSONArray()
        for (i in items) a.put(JSONObject().put("id", i.id).put("title", i.title).put("audio", i.audio).put("dur", i.dur).put("date", i.date).put("desc", i.desc))
        return JSONObject().put("items", a).toString()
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

}
