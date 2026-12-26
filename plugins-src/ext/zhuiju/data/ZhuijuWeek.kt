package com.github.tvbox.osc.mobile.ext.zhuiju.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** 周历里的一条更新：哪部剧、哪一集、本地时间几点 */
data class ZhuijuAirEntry(
    val follow: ZhuijuFollow,
    val airing: ZhuijuAiring,
    val local: ZonedDateTime,
) {
    val date: LocalDate get() = local.toLocalDate()
    val watched: Boolean get() = follow.progress.isWatched(airing.season, airing.number)
    val isPremiere: Boolean get() = airing.number == 1
    val isFinale: Boolean
        get() {
            val total = follow.progress.season(airing.season)?.total ?: 0
            return total > 1 && airing.number == total
        }
    val singleSeason: Boolean get() = follow.progress.seasonCount <= 1
    val id: String get() = "${follow.key}#${airing.season}:${airing.number}"

    /** 20:00；只知道日期时为 null */
    val timeText: String? get() = if (airing.timeKnown) "%02d:%02d".format(local.hour, local.minute) else null
}

/** 周历的一天 */
data class ZhuijuDay(val date: LocalDate, val entries: List<ZhuijuAirEntry>) {
    val weekdayLabel: String get() = zhuijuWeekdayLabel(date)
    val monthDayText: String get() = "${date.monthValue}月${date.dayOfMonth}日"
}

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

fun zhuijuWeekdayLabel(date: LocalDate): String = WEEKDAYS[date.dayOfWeek.value - 1]

/** 该日期所在周的周一 */
fun zhuijuWeekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** 11月23日 - 11月29日 */
fun zhuijuRangeText(start: LocalDate, days: Int = 7): String {
    val end = start.plusDays((days - 1).toLong())
    return "${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
}

/** 本周 / 下周 / 上周 / 3 周后 */
fun zhuijuWeekOffsetLabel(offset: Int): String = when {
    offset == 0 -> "本周"
    offset == 1 -> "下周"
    offset == -1 -> "上周"
    offset > 0 -> "$offset 周后"
    else -> "${-offset} 周前"
}

/** 把追更的排期摊进从 [start] 起的 [count] 天，同一天内按播出时间排（只知日期的排最前） */
fun zhuijuDays(follows: List<ZhuijuFollow>, start: LocalDate, count: Int, zone: ZoneId = ZoneId.systemDefault()): List<ZhuijuDay> {
    val end = start.plusDays(count.toLong())
    val entries = follows.asSequence()
        .filter { !it.isMovie }
        .flatMap { follow -> follow.airs.asSequence().map { ZhuijuAirEntry(follow, it, Instant.ofEpochMilli(it.airsAt).atZone(zone)) } }
        .filter { !it.date.isBefore(start) && it.date.isBefore(end) }
        .toList()
    val byDate = entries.groupBy { it.date }
    return (0 until count).map { i ->
        val date = start.plusDays(i.toLong())
        val list = byDate[date].orEmpty().sortedWith(
            compareBy<ZhuijuAirEntry>({ if (it.airing.timeKnown) 1 else 0 }, { it.local.toLocalTime() }, { it.follow.title }, { it.airing.number }),
        )
        ZhuijuDay(date, list)
    }
}

/** 待看（Up Next）：下一集已经播出、还没看完的剧，最近看过的排前面 */
fun zhuijuUpNext(follows: List<ZhuijuFollow>): List<ZhuijuFollow> = follows
    .filter { !it.isMovie && it.progress.nextIsAired && (it.progress.hasAny || it.lastPlay != null) }
    .sortedByDescending { maxOf(it.progress.lastWatchedAt ?: 0L, it.lastPlay?.playedAt ?: 0L, it.addedAt) }

/** 没开始看、已经有播出的剧（放在待看后面，引导开看） */
fun zhuijuNotStarted(follows: List<ZhuijuFollow>): List<ZhuijuFollow> = follows
    .filter { !it.isMovie && !it.progress.hasAny && it.lastPlay == null && it.progress.aired > 0 }
    .sortedByDescending { it.addedAt }

/** 即将回归 / 未定档：今天之后没有排期的剧 */
fun zhuijuUndated(follows: List<ZhuijuFollow>, now: Long = System.currentTimeMillis()): List<ZhuijuFollow> {
    val startOfToday = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return follows.filter { follow -> !follow.isMovie && follow.airs.none { it.airsAt >= startOfToday } && follow.metaFetchedAt != null }
        .sortedBy { it.title }
}

/**
 * 自然的时间说法：今晚 20:00 / 明早 9:00 / 周四 20:00 / 12月3日 20:00；
 * 只知道日期时去掉时刻：今天 / 明天 / 周四 / 12月3日。
 */
fun zhuijuAirPhrase(local: ZonedDateTime, timeKnown: Boolean, now: ZonedDateTime = ZonedDateTime.now(local.zone)): String {
    val days = ChronoUnit.DAYS.between(now.toLocalDate(), local.toLocalDate()).toInt()
    val time = "${local.hour}:%02d".format(local.minute)
    fun part(prefixMorning: String, prefixDay: String, prefixNight: String): String = when {
        !timeKnown -> prefixDay
        local.hour < 11 -> "$prefixMorning $time"
        local.hour < 18 -> "$prefixDay $time"
        else -> "$prefixNight $time"
    }
    return when {
        days == 0 -> part("今早", "今天", "今晚")
        days == 1 -> part("明早", "明天", "明晚")
        days == -1 -> part("昨早", "昨天", "昨晚")
        days in 2..6 -> if (timeKnown) "${zhuijuWeekdayLabel(local.toLocalDate())} $time" else zhuijuWeekdayLabel(local.toLocalDate())
        else -> if (timeKnown) "${local.monthValue}月${local.dayOfMonth}日 $time" else "${local.monthValue}月${local.dayOfMonth}日"
    }
}

fun zhuijuAirPhrase(airing: ZhuijuAiring, zone: ZoneId = ZoneId.systemDefault()): String =
    zhuijuAirPhrase(Instant.ofEpochMilli(airing.airsAt).atZone(zone), airing.timeKnown)

/** 还有 3 天 / 明天 / 今天 / 已播出 */
fun zhuijuCountdown(airing: ZhuijuAiring, zone: ZoneId = ZoneId.systemDefault()): String {
    val date = Instant.ofEpochMilli(airing.airsAt).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(LocalDate.now(zone), date).toInt()
    return when {
        days < 0 -> "已播出"
        days == 0 -> if (airing.timeKnown && airing.airsAt <= System.currentTimeMillis()) "已播出" else "今天"
        days == 1 -> "明天"
        else -> "还有 $days 天"
    }
}

/** 同一天同一部剧的几集合成一条（国产剧常一天两集） */
data class ZhuijuShowDay(val follow: ZhuijuFollow, val entries: List<ZhuijuAirEntry>) {
    val key: String get() = follow.key
    /** 当天第一集的时刻；只知道日期时为 null */
    val timeText: String? get() = entries.firstOrNull { it.airing.timeKnown }?.timeText
    val sortMinute: Int get() = entries.firstOrNull { it.airing.timeKnown }?.let { it.local.hour * 60 + it.local.minute } ?: -1
    val unwatched: Int get() = entries.count { !it.watched }
    val allWatched: Boolean get() = entries.all { it.watched }
}

fun zhuijuShowDays(day: ZhuijuDay): List<ZhuijuShowDay> =
    day.entries.groupBy { it.follow.key }
        .map { (_, list) -> ZhuijuShowDay(list.first().follow, list.sortedWith(compareBy({ it.airing.season }, { it.airing.number }))) }
        .sortedWith(compareBy({ it.sortMinute }, { it.follow.title }))

/** 一天的概况：日历格子上的「3集」和是否都看过 */
data class ZhuijuDayStat(val episodes: Int, val unwatched: Int, val shows: Int)

fun zhuijuDayStats(days: List<ZhuijuDay>): Map<LocalDate, ZhuijuDayStat> =
    days.filter { it.entries.isNotEmpty() }.associate { day ->
        day.date to ZhuijuDayStat(day.entries.size, day.entries.count { !it.watched }, day.entries.map { it.follow.key }.distinct().size)
    }

/** 月历网格：从当月 1 号所在周的周一开始，按需 5 或 6 行 */
fun zhuijuMonthGrid(month: YearMonth): List<LocalDate> {
    val start = zhuijuWeekStart(month.atDay(1))
    val end = month.atEndOfMonth()
    val weeks = ((ChronoUnit.DAYS.between(start, end) / 7) + 1).toInt()
    return (0 until weeks * 7).map { start.plusDays(it.toLong()) }
}

/** 2026年11月 */
fun zhuijuMonthTitle(month: YearMonth): String = "${month.year}年${month.monthValue}月"

/** [after] 之后最近的一个有更新的日子（空状态里提示「下次更新」） */
fun zhuijuNextUpdate(follows: List<ZhuijuFollow>, after: LocalDate, zone: ZoneId = ZoneId.systemDefault()): ZhuijuAirEntry? =
    follows.asSequence()
        .filter { !it.isMovie }
        .flatMap { follow -> follow.airs.asSequence().map { ZhuijuAirEntry(follow, it, Instant.ofEpochMilli(it.airsAt).atZone(zone)) } }
        .filter { it.date.isAfter(after) }
        .minByOrNull { it.airing.airsAt }

/** 排期覆盖的范围：本月初（或 7 天前）到 62 天后；超出这个范围的月份没有数据 */
fun zhuijuScheduleWindow(today: LocalDate): Pair<LocalDate, LocalDate> =
    minOf(today.withDayOfMonth(1), today.minusDays(7)) to today.plusDays(62)
