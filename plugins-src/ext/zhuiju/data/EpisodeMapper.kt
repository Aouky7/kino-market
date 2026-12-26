package com.github.tvbox.osc.mobile.ext.zhuiju.data

/**
 * 站源「第几集」→ Trakt「第几季第几集」。宁可漏报，不错报：
 * 标错集数会把用户 Trakt 上的进度弄乱，这比漏一集严重得多。
 *
 * 依次尝试：
 * 1. 集名里能解析出季/集号（S02E05、第2季第5集、第五集、EP05、05…）；
 * 2. 季号：集名里有就用，否则用详情页里选过的季，再否则只有一季的剧用第 1 季；
 * 3. 集号：集名里有就用，否则在季号来自「选过的季 / 只有一季」时用 episodeIndex + 1；
 * 都不确定 → null（不上报）。
 */
object EpisodeMapper {

    data class Mapped(val season: Int, val episode: Int)

    private const val MAX_EPISODE = 500

    private val sxe = Regex("""[Ss](\d{1,2})\s*[Ee][Pp]?(\d+)""")
    private val cnSeasonEpisode = Regex("""第\s*([0-9一二三四五六七八九十百零〇两]+)\s*季.*?第\s*([0-9一二三四五六七八九十百零〇两]+)\s*[集话話期]""")
    private val cnSeason = Regex("""第\s*([0-9一二三四五六七八九十百零〇两]+)\s*季""")
    private val cnEpisode = Regex("""第\s*([0-9一二三四五六七八九十百零〇两]+)\s*[集话話]""")
    private val ep = Regex("""(?i)\bEP?\.?\s*(\d+)\b""")
    private val bare = Regex("""^\s*(\d+)\s*$""")
    private val leading = Regex("""^\s*(\d+)(?:\s*[集话話]|\s*[-_.\s]|$)""")

    private val extra = Regex("""(?i)(?:特别篇|特別篇|花絮|预告|預告|番外)|^(?:SP|OVA|OAD)\s*[-._]?\s*\d*\b""")
    private val digitsOnly = Regex("""\d+""")

    /** 从集名里解析（季号可能为 null） */
    fun parse(name: String?): Pair<Int?, Int?> {
        val text = name?.trim().orEmpty()
        if (text.isEmpty()) return null to null
        sxe.find(text)?.let { return it.groupValues[1].toIntOrNull() to it.groupValues[2].toIntOrNull()?.takeIf { e -> e in 1..MAX_EPISODE } }
        cnSeasonEpisode.find(text)?.let { return chineseNumber(it.groupValues[1]) to chineseNumber(it.groupValues[2])?.takeIf { e -> e in 1..MAX_EPISODE } }
        val season = cnSeason.find(text)?.let { chineseNumber(it.groupValues[1]) }
        val episode = cnEpisode.find(text)?.let { chineseNumber(it.groupValues[1]) }
            ?: ep.find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: bare.find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: leading.find(text)?.groupValues?.get(1)?.toIntOrNull()
        return season to episode?.takeIf { it in 1..MAX_EPISODE }
    }

    /**
     * @param selectedSeason 详情页里为这部剧选过的季（TMDB 页选季记录）
     * @param seasonCount 正片季数（不含特别篇）；不知道时为 null
     */
    fun map(episodeName: String?, episodeIndex: Int?, selectedSeason: Int?, seasonCount: Int?): Mapped? {
        val (parsedSeason, parsedEpisode) = parse(episodeName)
        // S00 is a special, never an invitation to use the selected regular season.
        if (parsedSeason == 0 || extra.containsMatchIn(episodeName.orEmpty())) return null
        val season = parsedSeason?.takeIf { it > 0 }
            ?: selectedSeason?.takeIf { it > 0 }
            ?: 1.takeIf { seasonCount == 1 } ?: return null
        // An explicitly numbered but unsupported episode (e.g. 20241120 or EP000)
        // is not an anonymous entry: don't silently report its playlist position.
        val text = episodeName?.trim().orEmpty()
        if (parsedEpisode == null && (digitsOnly.matches(text) ||
                ep.containsMatchIn(text) || cnEpisode.containsMatchIn(text) || leading.containsMatchIn(text))) return null
        if (seasonCount != null && seasonCount > 0 && season > seasonCount) return null
        val episode = parsedEpisode ?: if (episodeIndex != null && episodeIndex >= 0 && (parsedSeason == null)) episodeIndex + 1 else null
        if (episode == null || episode !in 1..MAX_EPISODE) return null
        return Mapped(season, episode)
    }

    /** 0-9 数字串或「十二」「二十三」「一百零五」这类中文数字 */
    fun chineseNumber(raw: String): Int? {
        val text = raw.trim()
        text.toIntOrNull()?.let { return it }
        if (text.isEmpty()) return null
        if (text.all { it == '零' || it == '〇' }) return 0
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0
        var current = 0
        for (ch in text) {
            when (ch) {
                '百' -> { total += (if (current == 0) 1 else current) * 100; current = 0 }
                '十' -> { total += (if (current == 0) 1 else current) * 10; current = 0 }
                else -> current = digits[ch] ?: return null
            }
        }
        return (total + current).takeIf { it > 0 }
    }
}

/** A manual uncheck during the final credits wins. A new episode/rewatch may cross 85% again. */
internal class PlaybackMarkGate {
    private var last: String? = null
    @Synchronized fun crossed(key: String?, eligible: Boolean): Boolean {
        if (!eligible || key == null) {
            last = null
            return false
        }
        if (key == last) return false
        last = key
        return true
    }
}
