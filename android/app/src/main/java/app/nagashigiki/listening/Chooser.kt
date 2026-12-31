package app.nagashigiki.listening

import kotlin.random.Random

/** Web 版と同じ考え方で、チャンネル・残り時間に合う次の1本を選ぶ */
class Chooser(private val store: Store) {
    private val now get() = System.currentTimeMillis()
    private val day = 86_400_000L

    private fun sourceOf(e: Episode) = Catalog.SOURCES.first { it.id == e.src }
    private fun fits(e: Episode, remaining: Long) = remaining > 0 && e.dur >= 60 && e.dur <= remaining * 1.1
    private fun unheard(e: Episode, avoid: Set<String>) = !store.progress(e.key).done && e.key !in avoid

    fun pool(channel: String = store.channel): List<Episode> = when (channel) {
        "digest" -> digest()
        "related" -> related()
        else -> {
            val topics = store.topics; val levels = store.levels
            Catalog.SOURCES.filter { it.level in levels && it.topics.any { t -> t in topics } }.flatMap { store.episodes(it.id) }
        }
    }

    private fun digest(): List<Episode> = Catalog.NEWS_ORDER.mapNotNull { id ->
        store.episodes(id).maxByOrNull { it.date }?.takeIf { it.date > now - 3 * day }
    }

    private var re: Regex? = null; private var reKey = ""
    private fun regex(): Regex? {
        val words = store.topics.flatMap { Catalog.KEYWORDS[it] ?: emptyList() } +
            store.keywords.split(',', '、', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val key = words.joinToString("|")
        if (key != reKey) { reKey = key; re = if (words.isEmpty()) null else Regex("\\b(" + words.joinToString("|") { Regex.escape(it) } + ")s?\\b", RegexOption.IGNORE_CASE) }
        return re
    }
    fun score(e: Episode): Int {
        val r = regex() ?: return 0
        return r.findAll(e.title).count() * 3 + minOf(r.findAll(e.desc).count(), 4)
    }
    private fun related() = Catalog.SOURCES.flatMap { store.episodes(it.id) }.filter { it.date > now - 14 * day && score(it) > 0 }

    fun choose(channel: String, remaining: Long, avoid: Set<String>): Episode? {
        when (channel) {
            "digest" -> {
                val l = digest().filter { unheard(it, avoid) }
                if (l.isEmpty()) return null
                return if (remaining > 0 && !fits(l[0], remaining)) l.firstOrNull { fits(it, remaining) } ?: l[0] else l[0]
            }
            "related" -> {
                var l = related().filter { unheard(it, avoid) }
                if (l.isEmpty()) return null
                if (remaining > 0 && l.any { fits(it, remaining) } && Random.nextDouble() < 0.7) l = l.filter { fits(it, remaining) }
                return weighted(l) { e -> score(e) * (if (now - e.date < 2 * day) 3.0 else if (now - e.date < 7 * day) 2.0 else 1.0) }
            }
        }
        var pool = pool("mix").filter { unheard(it, avoid) }
        if (pool.isEmpty()) return null
        // 新着（90日以内）と過去回を半々で
        val recent = Random.nextBoolean()
        pool.filter { if (recent) it.date >= now - 90 * day else it.date < now - 90 * day }.takeIf { it.isNotEmpty() }?.let { pool = it }
        pool.filter { store.progress(it.key).last < now - 3 * day }.takeIf { it.isNotEmpty() }?.let { pool = it }
        val bySrc = pool.groupBy { it.src }
        var ids = bySrc.keys.toList()
        if (remaining > 0) {
            val withFit = ids.filter { id -> bySrc[id]!!.any { fits(it, remaining) } }
            if (withFit.isNotEmpty() && Random.nextDouble() < (if (remaining <= 900) 0.8 else 0.5)) ids = withFit
        }
        var list = bySrc[ids.random()]!!
        if (remaining > 0 && list.any { fits(it, remaining) }) list = list.filter { fits(it, remaining) }
        return list.random()
    }

    /** 続きの位置、または長い回なら途中から（冒頭の広告や前置きを避ける） */
    fun startPos(e: Episode, remaining: Long, channel: String): Long {
        val p = store.progress(e.key)
        if (p.pos > 30 && (e.dur == 0L || p.pos < e.dur - 60)) return p.pos
        if (channel != "digest" && remaining > 0 && e.dur > remaining * 1.5) return (e.dur * (0.08 + Random.nextDouble() * 0.62)).toLong()
        return 0
    }

    private fun weighted(l: List<Episode>, w: (Episode) -> Double): Episode {
        val ws = l.map(w); var r = Random.nextDouble() * ws.sum()
        l.forEachIndexed { i, e -> r -= ws[i]; if (r <= 0) return e }
        return l.last()
    }

    fun label(e: Episode) = sourceOf(e).name
}
