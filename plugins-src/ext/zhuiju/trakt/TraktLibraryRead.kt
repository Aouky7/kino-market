package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter

internal data class TraktLibraryRead(
    val watchlist: List<TraktMedia>,
    val watchKeys: Set<String>,
    val hidden: Set<String>,
    val items: List<TraktCalendarItem>,
    val calendarShows: List<TraktMedia>,
    val calendar: Set<String>,
    val continuing: Set<String>,
    val preloaded: Map<String, TraktProgressSnapshot>,
)

/** Read an entire library diff before the caller commits destructive changes. A title's progress
 * can prove that watching started, but can never create a follow for an unrelated history item. */
internal suspend fun TraktEndpoints.readLibrary(
    local: List<ZhuijuFollow>, previous: Set<String>, oldManaged: Set<String>,
    previousContinuing: Set<String>, pushedWatchKeys: Set<String>,
    listsChanged: Boolean, calendarStale: Boolean, from: LocalDate, through: LocalDate, zone: ZoneId,
): TraktLibraryRead {
    fun keyOf(item: TraktMedia): String? = item.followKey ?: item.ids.trakt?.let { id ->
        local.singleOrNull { it.isMovie == item.isMovie && it.traktId == id }?.key
    }

    // Fetch before deleting anything: incomplete network responses are not negative evidence.
    val watchlist = if (listsChanged) watchlist() else emptyList()
    val watchKeys = if (listsChanged) watchlist.mapNotNull(::keyOf).toSet() else previous
    val hidden = if (calendarStale) hiddenCalendarShows().mapNotNull(::keyOf).toSet() else emptySet()
    val items = if (calendarStale) {
        val all = ArrayList<TraktCalendarItem>()
        var cursor = from.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDate()
        val end = through.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1).atZone(ZoneOffset.UTC).toLocalDate()
        while (!cursor.isAfter(end)) {
            val days = (ChronoUnit.DAYS.between(cursor, end) + 1).coerceAtMost(33).toInt()
            all += myCalendar(cursor.format(DateTimeFormatter.ISO_LOCAL_DATE), days)
            cursor = cursor.plusDays(days.toLong())
        }
        all.filter { it.season > 0 && it.number > 0 && keyOf(it.show) !in hidden &&
            Instant.ofEpochMilli(it.firstAired).atZone(zone).toLocalDate() in from..through }
            .distinctBy { Triple(keyOf(it.show), it.season, it.number) }
    } else emptyList()
    val calendarShows = items.map { it.show }.distinctBy(::keyOf)
    val calendar = calendarShows.mapNotNull(::keyOf).toSet()
    var continuing = previousContinuing + pushedWatchKeys +
        local.filter { !it.isMovie && it.key in oldManaged && it.progress.hasAny }.map { it.key }
    val preloaded = mutableMapOf<String, TraktProgressSnapshot>()
    if (listsChanged) {
        // Watching on another device can also auto-remove a show before we've seen its first mark.
        val ambiguous = (previous - watchKeys - hidden - continuing - calendar)
            .intersect(local.filterNot { it.isMovie }.map { it.key }.toSet())
        if (ambiguous.isNotEmpty()) {
            // Read only these known shows, not the account's entire lifetime watching history.
            val gate = Semaphore(4)
            preloaded.putAll(coroutineScope {
                local.filter { it.key in ambiguous }.map { show -> async { gate.withPermit {
                    show.key to progressSnapshot(TraktIds(tmdb = show.tmdbInt, trakt = show.traktId))
                } } }.awaitAll().toMap()
            })
            continuing += preloaded.filterValues { it.hasHistory }.keys
        }
    }
    return TraktLibraryRead(watchlist, watchKeys, hidden, items, calendarShows, calendar, continuing, preloaded)
}
