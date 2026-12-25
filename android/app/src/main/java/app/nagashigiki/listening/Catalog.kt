package app.nagashigiki.listening

// 番組の一覧（Web 版 listening/index.html の DEFAULTS・NEWS と同じもの。YouTube は画面オフで止まるので入れない）
data class Source(
    val id: String,
    val name: String,
    val feed: String,
    val topics: List<String>,
    val level: Int,
    val news: Boolean = false,
)

object Catalog {
    val TOPICS = linkedMapOf(
        "biz" to "ビジネス", "startup" to "スタートアップ", "space" to "宇宙", "security" to "安全保障",
        "rf" to "電波・通信", "tech" to "テック・科学", "general" to "英語学習",
    )
    val LEVELS = linkedMapOf(1 to "やさしい", 2 to "ふつう", 3 to "むずかしい")
    val CHANNELS = linkedMapOf("mix" to "おまかせ", "digest" to "ニュースまとめ", "related" to "関連ニュース")
    val TIMES = listOf(3, 5, 10, 15, 30, 60, 0) // 0 = 無制限

    fun timeLabel(min: Int) = when (min) { 0 -> "無制限"; 60 -> "1時間"; else -> "${min}分" }

    val SOURCES = listOf(
        Source("d0", "6 Minute English (BBC)", "https://podcasts.files.bbci.co.uk/p02pc9tn.rss", listOf("general"), 1),
        Source("d1", "As It Is (VOA Learning English)", "https://learningenglish.voanews.com/podcast/?count=20&zoneId=3521", listOf("general"), 1),
        Source("d2", "Business English Pod", "http://feeds.feedburner.com/businessenglishpod", listOf("general", "biz"), 1),
        Source("d3", "NASA's Curious Universe", "https://feeds.megaphone.fm/NATIONALAERONAUTICSANDSPACEADMINISTRATION8162188566", listOf("space"), 1),
        Source("d4", "The Indicator from Planet Money", "https://feeds.npr.org/510325/podcast.xml", listOf("biz"), 2, news = true),
        Source("d5", "Planet Money", "https://feeds.npr.org/510289/podcast.xml", listOf("biz"), 2),
        Source("d6", "Business Daily (BBC)", "https://podcasts.files.bbci.co.uk/p002vsxs.rss", listOf("biz"), 2, news = true),
        Source("d7", "HBR IdeaCast", "http://feeds.harvardbusiness.org/harvardbusiness/ideacast", listOf("biz"), 2),
        Source("d8", "How I Built This", "https://feeds.megaphone.fm/VMP2035168248", listOf("startup", "biz"), 2),
        Source("d9", "Masters of Scale", "https://rss.art19.com/masters-of-scale", listOf("startup", "biz"), 2),
        Source("d10", "Y Combinator Startup Podcast", "https://anchor.fm/s/8c1524bc/podcast/rss", listOf("startup"), 3),
        Source("d11", "The a16z Show", "https://feeds.simplecast.com/JGE3yC0V", listOf("startup", "tech"), 3),
        Source("d12", "Houston We Have a Podcast (NASA)", "https://feeds.megaphone.fm/NATIONALAERONAUTICSANDSPACEADMINISTRATION1776343825", listOf("space"), 2),
        Source("d14", "Main Engine Cut Off", "https://feeds.simplecast.com/Zg9AF5cA", listOf("space", "biz"), 3),
        Source("d15", "Off-Nominal", "https://feeds.simplecast.com/iyz_ESAp", listOf("space"), 3),
        Source("d16", "The President's Inbox (CFR)", "https://feed.podbean.com/thepresidentsinbox/feed.xml", listOf("security"), 2),
        Source("d17", "War on the Rocks", "https://rss.libsyn.com/shows/70702/destinations/298196.xml", listOf("security"), 3),
        Source("d18", "Defense One Radio", "https://rss.libsyn.com/shows/241712/destinations/1807268.xml", listOf("security"), 3),
        Source("d19", "The Foreign Affairs Interview", "https://feed.podbean.com/foreignaffairsmagazine/feed.xml", listOf("security"), 3),
        Source("d20", "From the Crows' Nest（電子戦）", "https://feeds.transistor.fm/from-the-crows-nest", listOf("security", "rf"), 3),
        Source("d21", "Constellations（衛星通信）", "https://constellations.libsyn.com/rss", listOf("space", "rf"), 3),
        Source("d22", "The Amp Hour（電子回路）", "https://theamphour.com/feed/podcast", listOf("rf", "tech"), 3),
        Source("d23", "Ham Radio Workbench（無線）", "https://rss.libsyn.com/shows/102742/destinations/546203.xml", listOf("rf"), 3),
        Source("d25", "Nature Podcast", "https://feeds.acast.com/public/shows/0185cea5-9e3b-4b82-a887-26f91f92765f", listOf("tech"), 3),
        // 毎日のニュース（「ニュースまとめ」でこの順に流す）
        Source("n0", "NPR News Now", "https://feeds.npr.org/500005/podcast.xml", listOf("general"), 2, news = true),
        Source("n1", "Marketplace Morning Report", "https://feeds.publicradio.org/public_feeds/marketplace-morning-report", listOf("biz"), 2, news = true),
        Source("n2", "WSJ Tech News Briefing", "https://video-api.shdsvc.dowjones.io/api/podcasts/the%20wall%20street%20journal%20tech%20talk/feed", listOf("tech", "startup"), 2, news = true),
        Source("n3", "T-Minus Space-Cyber Briefing", "https://rss.pdrl.fm/2efb39/feeds.megaphone.fm/t-minus-space-daily", listOf("space", "security"), 3, news = true),
        Source("n4", "Equity (TechCrunch)", "https://feeds.megaphone.fm/YFL6537156961", listOf("startup"), 3, news = true),
        Source("n5", "Global News Podcast (BBC)", "https://podcasts.files.bbci.co.uk/p02nq0gn.rss", listOf("security", "general"), 2, news = true),
        Source("n6", "Defense & Aerospace Report", "https://feeds.soundcloud.com/users/soundcloud:users:276288852/sounds.rss", listOf("security", "space"), 3, news = true),
    )
    val NEWS_ORDER = listOf("n0", "n1", "n2", "n3", "n4", "n5", "n6", "d4", "d6")

    val KEYWORDS = mapOf(
        "biz" to listOf("economy", "market", "earnings", "tariff", "inflation", "trade", "supply chain", "manufacturing", "industry", "investor"),
        "startup" to listOf("startup", "start-up", "venture", "vc", "funding", "raises", "ipo", "founder", "unicorn", "seed round", "series a", "acquisition", "deep tech"),
        "space" to listOf("space", "satellite", "orbit", "launch", "rocket", "nasa", "jaxa", "esa", "spacex", "blue origin", "moon", "lunar", "mars", "starship", "spacecraft", "starlink", "space force"),
        "security" to listOf("defense", "defence", "security", "military", "pentagon", "nato", "army", "navy", "air force", "missile", "drone", "china", "taiwan", "japan", "ukraine", "cyber", "intelligence", "deterrence"),
        "rf" to listOf("radio", "radar", "spectrum", "wireless", "5g", "6g", "antenna", "electromagnetic", "rf", "frequency", "satcom", "jamming", "electronic warfare", "microwave", "stealth"),
        "tech" to listOf("ai", "semiconductor", "chip", "chips", "materials", "battery", "quantum", "aerospace", "aviation", "aircraft", "evtol", "robot", "nuclear", "energy"),
    )
}
