package com.github.tvbox.osc.mobile.ext.zhuiju.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一集的播出。Trakt 日历给精确时刻（UTC 换算到本地）；TMDB 兜底只有日期，[timeKnown] 为 false，
 * [airsAt] 取本地当天 0 点。
 */
data class ZhuijuAiring(
    val season: Int,
    val number: Int,
    val airsAt: Long,
    val timeKnown: Boolean = true,
    val title: String? = null,
    val source: String = SOURCE_TRAKT,
) {
    /** S2 · E6 */
    val code: String get() = "S$season · E$number"

    /** 第 2 季第 6 集；只有一季时省掉季号 */
    fun label(singleSeason: Boolean = false): String =
        if (singleSeason || season <= 0) "第 $number 集" else "第 $season 季第 $number 集"

    fun toJson(): JSONObject = JSONObject()
        .put("s", season).put("e", number).put("at", airsAt).put("tk", timeKnown)
        .put("t", title ?: "").put("src", source)

    companion object {
        const val SOURCE_TRAKT = "trakt"
        const val SOURCE_TMDB = "tmdb"

        fun fromJson(json: JSONObject): ZhuijuAiring? {
            val at = json.optLong("at", 0L)
            if (at <= 0) return null
            return ZhuijuAiring(
                season = json.optInt("s"),
                number = json.optInt("e"),
                airsAt = at,
                timeKnown = json.optBoolean("tk", true),
                title = json.optString("t").takeIf { it.isNotBlank() && it != "null" },
                source = json.optString("src", SOURCE_TRAKT),
            )
        }
    }
}

/** Trakt wins for a matching episode, not for every other episode of the show. */
internal fun mergeZhuijuAirings(trakt: List<ZhuijuAiring>, tmdb: List<ZhuijuAiring>): List<ZhuijuAiring> =
    (trakt + tmdb).distinctBy { it.season to it.number }.sortedBy { it.airsAt }

/** 播出平台（TMDB networks）：名字 + 台标 */
data class ZhuijuPlatform(val name: String, val logo: String = "") {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("logo", logo)

    companion object {
        fun fromJson(json: JSONObject): ZhuijuPlatform? =
            json.optString("name").takeIf { it.isNotBlank() }?.let { ZhuijuPlatform(it, json.optString("logo")) }
    }
}

/** 一季的进度：[aired] 已播集数，[total] 全季集数（含未播，来自 TMDB，可能为 0 表示不知道） */
data class ZhuijuSeasonProgress(
    val number: Int,
    val aired: Int,
    val total: Int = 0,
    val watched: Set<Int> = emptySet(),
) {
    val episodeCount: Int get() = maxOf(aired, total, watched.maxOrNull() ?: 0)

    fun toJson(): JSONObject = JSONObject()
        .put("n", number).put("a", aired).put("t", total).put("w", JSONArray(watched.sorted()))

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuSeasonProgress(
            number = json.optInt("n"),
            aired = json.optInt("a"),
            total = json.optInt("t"),
            watched = json.optJSONArray("w")
                ?.let { arr -> (0 until arr.length()).map { arr.optInt(it) }.filter { it > 0 }.toSet() }
                .orEmpty(),
        )
    }
}

/**
 * 观看进度。连了 Trakt 时以 Trakt 为准（progress/watched），本机标记先生效再推上去；
 * 没连时完全在本机维护，已播集数来自 TMDB。特别篇（第 0 季）不计入进度。
 */
data class ZhuijuProgress(
    val seasons: List<ZhuijuSeasonProgress> = emptyList(),
    val lastWatchedAt: Long? = null,
) {
    private val regular: List<ZhuijuSeasonProgress> get() = seasons.filter { it.number > 0 }.sortedBy { it.number }

    val aired: Int get() = regular.sumOf { it.aired }
    val completed: Int get() = regular.sumOf { s -> s.watched.count { it in 1..s.aired } }
    val hasAny: Boolean get() = regular.any { it.watched.isNotEmpty() }
    val seasonCount: Int get() = regular.size
    val isCaughtUp: Boolean get() = aired > 0 && completed >= aired

    fun season(number: Int): ZhuijuSeasonProgress? = seasons.firstOrNull { it.number == number }

    fun isWatched(season: Int, episode: Int): Boolean = season(season)?.watched?.contains(episode) == true

    fun isAired(season: Int, episode: Int): Boolean = (season(season)?.aired ?: 0) >= episode

    /** 0~1；不知道已播集数时为 null */
    val fraction: Float? get() = if (aired <= 0) null else (completed.toFloat() / aired).coerceIn(0f, 1f)

    /** Prefer the episode after the furthest check. If it isn't aired (or doesn't exist),
     * fill an actual gap rather than treating one tap on the finale as "caught up". */
    val next: Pair<Int, Int>?
        get() {
            val list = regular
            val firstGap = list.firstNotNullOfOrNull { s ->
                (1..s.aired).firstOrNull { it !in s.watched }?.let { s.number to it }
            }
            val furthest = list.lastOrNull { it.watched.isNotEmpty() }
            if (furthest == null)
                return firstGap ?: list.firstOrNull { it.total > 0 }?.let { it.number to 1 }
            val episode = furthest.watched.maxOrNull()!!
            val following = if (episode < maxOf(furthest.aired, furthest.total)) furthest.number to episode + 1
                else list.firstOrNull { it.number > furthest.number && (it.aired > 0 || it.total > 0) }?.let { it.number to 1 }
            return following?.takeIf { isAired(it.first, it.second) } ?: firstGap ?: following
        }

    /** 下一集已经播出（可以接着看） */
    val nextIsAired: Boolean get() = next?.let { isAired(it.first, it.second) } == true

    fun withWatched(season: Int, episodes: Collection<Int>, watched: Boolean, at: Long = System.currentTimeMillis()): ZhuijuProgress {
        if (episodes.isEmpty()) return this
        val list = seasons.toMutableList()
        val index = list.indexOfFirst { it.number == season }
        val current = if (index >= 0) list[index] else ZhuijuSeasonProgress(number = season, aired = 0)
        val nextSet = if (watched) current.watched + episodes else current.watched - episodes.toSet()
        val updated = current.copy(watched = nextSet)
        if (index >= 0) list[index] = updated else list += updated
        return copy(seasons = list.sortedBy { it.number }, lastWatchedAt = if (watched) at else lastWatchedAt)
    }

    /** 「看到这一集为止」：之前各季已播的和本季 1..[episode] 都算看过；返回每季新增的集 */
    fun episodesUpTo(season: Int, episode: Int): Map<Int, List<Int>> {
        val result = LinkedHashMap<Int, List<Int>>()
        regular.filter { it.number < season }.forEach { s ->
            val count = maxOf(s.aired, s.watched.maxOrNull() ?: 0)
            val missing = (1..count).filterNot { it in s.watched }
            if (missing.isNotEmpty()) result[s.number] = missing
        }
        val current = season(season)
        val missing = (1..episode).filterNot { current?.watched?.contains(it) == true }
        if (missing.isNotEmpty()) result[season] = missing
        return result
    }

    /** 合入新的季信息（已播 / 总集数），保留已看记录 */
    fun withSeasonCounts(counts: List<ZhuijuSeasonProgress>, keepHigherAired: Boolean = true): ZhuijuProgress {
        val byNumber = seasons.associateBy { it.number }.toMutableMap()
        counts.forEach { incoming ->
            val old = byNumber[incoming.number]
            byNumber[incoming.number] = if (old == null) {
                incoming.copy(watched = emptySet())
            } else {
                old.copy(
                    aired = if (keepHigherAired) maxOf(old.aired, incoming.aired) else incoming.aired,
                    total = if (incoming.total > 0) incoming.total else old.total,
                )
            }
        }
        return copy(seasons = byNumber.values.sortedBy { it.number })
    }

    fun toJson(): JSONObject = JSONObject()
        .put("seasons", JSONArray().apply { seasons.forEach { put(it.toJson()) } })
        .put("lastWatchedAt", lastWatchedAt ?: 0L)

    companion object {
        fun fromJson(json: JSONObject?): ZhuijuProgress {
            json ?: return ZhuijuProgress()
            val arr = json.optJSONArray("seasons")
            return ZhuijuProgress(
                seasons = arr?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i)?.let(ZhuijuSeasonProgress::fromJson) } }.orEmpty(),
                lastWatchedAt = json.optLong("lastWatchedAt", 0L).takeIf { it > 0 },
            )
        }
    }
}

private const val CN_NUM = "[0-9一二三四五六七八九十两]+"

/** 站源标题里的噪音：集数、清晰度、语言、版本、平台标签 */
private val CJK_NOISE = Regex(
    "(全\\s*\\d+\\s*集|\\d+\\s*集全|更新至?\\s*第?\\s*\\d+\\s*[集期话]?|共\\s*\\d+\\s*集|第\\s*\\d+\\s*[集期话]|" +
        "已?完结|连载中?|热播|独播|首播|抢先版?|精编版?|未删减版?|删减版|导演剪辑版|加长版|特别版|纯享版|" +
        "TV\\s*版|DVD\\s*版|电视剧版?|网剧版?|国语版?|粤语版?|国粤双语|普通话版?|日语版?|韩语版?|英语版?|" +
        "中字|中英字幕|中英双字|中英|双语|简繁|内封|外挂字幕|无字幕|字幕版|高清|超清|蓝光|原画|60\\s*帧|杜比(视界|全景声)?)",
)
private val LATIN_NOISE = Regex("""\b(HD|BD|HDR|SDR|4K|8K|1080[PIpi]|720[Pp]|2160[Pp]|WEB-?DL|WEB|HDTV|BluRay|x26[45]|HEVC|AAC|TC|TS)\b""", RegexOption.IGNORE_CASE)
private val SEASON_MARK = Regex("""(第\s*($CN_NUM)\s*季|[Ss]eason\s*(\d{1,2})|\b[Ss](\d{1,2})\b)""")

/** 把源站标题清成适合搜索的名字：去括号内容、集数/清晰度/语言/版本等后缀和季号 */
fun zhuijuCleanTitle(raw: String): String {
    val source = raw.trim()
    if (source.isEmpty()) return source
    var text = source.replace(Regex("""[\[\(（【《〈「『][^\]\)）】》〉」』]*[\]\)）】》〉」』]"""), " ")
    text = text.replace(CJK_NOISE, " ").replace(LATIN_NOISE, " ").replace(SEASON_MARK, " ")
    text = text.replace(Regex("""[·\-—_:：|/~～]+\s*$"""), " ").replace(Regex("""^\s*[·\-—_:：|/~～]+"""), " ")
    text = text.replace(Regex("""\s+"""), " ").trim()
    return text.ifEmpty { source }
}

/** 标题里写明的季号：第二季 / Season 2 / S2；没写返回 null（不从「庆余年2」这种结尾数字猜） */
fun zhuijuSeasonHint(raw: String?): Int? {
    val match = SEASON_MARK.find(raw.orEmpty()) ?: return null
    val value = match.groupValues.drop(2).firstOrNull { it.isNotEmpty() } ?: return null
    return EpisodeMapper.chineseNumber(value)?.takeIf { it in 1..60 }
}

/**
 * 自动匹配依次尝试的名字：清洗后的标题 → 去掉结尾数字（「庆余年2」→「庆余年」）→
 * 冒号 / 空格前的主标题（「XX：风起篇」→「XX」）→ 原标题。去重，最多 4 个。
 */
fun zhuijuTitleVariants(raw: String): List<String> {
    val cleaned = zhuijuCleanTitle(raw)
    val list = mutableListOf(cleaned)
    Regex("""^(.*[\u4e00-\u9fa5])\s*\d{1,2}$""").find(cleaned)?.let { list += it.groupValues[1].trim() }
    cleaned.split(Regex("""[：:·—]|\s{1,}""")).firstOrNull()?.trim()?.takeIf { it.length >= 2 && it != cleaned }?.let { list += it }
    list += raw.trim()
    return list.filter { it.isNotBlank() }.distinct().take(4)
}

/** Trakt / TMDB 的占位集名（Episode 16、第16集）不显示 */
fun zhuijuEpisodeTitle(raw: String?): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
    if (Regex("""^(Episode|Ep\.?|E)\s*\d+$""", RegexOption.IGNORE_CASE).matches(text)) return null
    if (Regex("""^第\s*$CN_NUM\s*[集话話期]$""").matches(text)) return null
    return text
}
