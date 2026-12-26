package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuProgress
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSeasonProgress
import org.json.JSONArray
import org.json.JSONObject

/** A missing episode in a response is not the same as an explicit completed=false. */
internal class TraktProgressSnapshot private constructor(
    val seasons: Map<Int, Season>,
    val lastWatchedAt: Long?,
    val hasHistory: Boolean,
    val traktId: Long?,
) {
    data class Season(val aired: Int, val episodes: Map<Int, Boolean>)

    fun state(season: Int, episode: Int): Boolean? = seasons[season]?.episodes?.get(episode)

    /** Only the server's explicit flags replace local flags. Newer queued intents win, in order. */
    fun apply(old: ZhuijuProgress, pending: List<TraktOp>, mergeLocal: Boolean): ZhuijuProgress {
        val numbers = (old.seasons.map { it.number } + seasons.keys + pending.map { it.season }).distinct().sorted()
        val result = numbers.map { n ->
            val local = old.season(n) ?: ZhuijuSeasonProgress(n, aired = 0)
            val remote = seasons[n]
            val watched = local.watched.toMutableSet()
            remote?.episodes?.forEach { (e, seen) ->
                if (seen) watched.add(e) else if (!mergeLocal) watched.remove(e)
            }
            for (op in pending) if (op.season == n) {
                if (op.action == TraktOp.WATCH) watched.addAll(op.episodes) else watched.removeAll(op.episodes.toSet())
            }
            local.copy(aired = maxOf(local.aired, remote?.aired ?: 0), watched = watched)
        }
        val hasLocalMarks = result.any { s -> s.watched.any { state(s.number, it) != true } }
        val last = when {
            result.none { it.watched.isNotEmpty() } -> null
            hasLocalMarks -> listOfNotNull(lastWatchedAt, old.lastWatchedAt).maxOrNull()
            else -> lastWatchedAt ?: old.lastWatchedAt
        }
        return ZhuijuProgress(result, last)
    }

    companion object {
        fun parse(json: JSONObject, traktId: Long? = null): TraktProgressSnapshot {
            val seasons = linkedMapOf<Int, Season>()
            val array = json.optJSONArray("seasons") ?: invalidTraktData("观看进度缺少 seasons")
            for (season in array.requiredObjects()) {
                val n = season.optInt("number", -1)
                if (n == 0) continue
                if (n < 1 || n in seasons) invalidTraktData("观看进度的季号无效或重复")
                val episodes = linkedMapOf<Int, Boolean>()
                val rows = season.optJSONArray("episodes") ?: invalidTraktData("观看进度缺少分集列表")
                for (episode in rows.requiredObjects()) {
                    val e = episode.optInt("number", -1)
                    val seen = episode.opt("completed") as? Boolean ?: invalidTraktData("分集缺少已看状态")
                    if (e < 1 || e in episodes) invalidTraktData("观看进度的集号无效或重复")
                    episodes[e] = seen
                }
                seasons[n] = Season(season.optInt("aired").coerceAtLeast(0), episodes)
            }
            val last = parseInstant(json.optString("last_watched_at"))
            return TraktProgressSnapshot(seasons, last,
                last != null || json.optInt("completed") > 0 || seasons.values.any { true in it.episodes.values }, traktId)
        }
    }
}

internal fun invalidTraktData(reason: String): Nothing =
    throw TraktException(502, "Trakt 数据不完整：$reason；已保留本机记录")

internal fun JSONArray.requiredObjects(): List<JSONObject> =
    (0 until length()).map { optJSONObject(it) ?: invalidTraktData("列表条目格式错误") }

/** A watchlist is a queue of things to start, not the user's entire follow library.
 *  A calendar is only positive evidence. An empty date window never means unfollow.
 *  Do not discover arbitrary new follows from a user's lifetime watch history.
 */
internal object TraktMembership {
    fun removals(
        previousWatchlist: Set<String>, watchlist: Set<String>, managed: Set<String>,
        continuing: Set<String>, calendar: Set<String>, hidden: Set<String>, pending: Set<String>,
        pendingFollows: Set<String> = pending,
    ): Set<String> {
        val explicitlyHidden = (hidden intersect managed) - watchlist
        val watchlistOnlyRemoved = previousWatchlist - watchlist - continuing - calendar - hidden
        // A watch operation is not a re-follow. Once a remote unfollow is explicit its
        // independent history write can finish without recreating the library row.
        return (explicitlyHidden - pendingFollows) + (watchlistOnlyRemoved - pending)
    }
}

/** Every edit has its own ID. An in-flight payload may shrink, but must NEVER grow under
 *  the same ID, nor may an opposite intent disappear just because its predecessor is in flight. */
internal fun enqueueEpisodeIntent(ops: List<TraktOp>, next: TraktOp): List<TraktOp> {
    val changed = next.episodes.toSet()
    return ops.mapNotNull { old ->
        if (!old.isEpisode || !old.sameItem(next) || old.season != next.season) old
        else {
            val rest = old.episodes.filterNot(changed::contains)
            when {
                rest.isEmpty() -> null
                rest.size == old.episodes.size -> old
                else -> old.copy(episodes = rest)
            }
        }
    } + next
}

/** Only acknowledge an actual readback, not a 2xx, a missing season or an empty candidate set. */
internal fun reconcileEpisodeWrites(
    ops: List<TraktOp>, key: String, snapshot: TraktProgressSnapshot,
): List<TraktOp> = ops.mapNotNull { op ->
    if (!op.isEpisode || !op.matches(key) || !op.verify) op
    else {
        val remaining = op.episodes.filterNot { snapshot.state(op.season, it) == (op.action == TraktOp.WATCH) }
        when {
            remaining.isEmpty() -> null
            remaining.size == op.episodes.size -> op
            else -> op.copy(episodes = remaining)
        }
    }
}

internal fun traktProgressTargets(
    local: List<ZhuijuFollow>, managed: Set<String>, discovered: Set<String>,
    dirty: Set<String>, sent: List<TraktOp>, full: Boolean,
): Map<String, TraktIds> {
    val result = linkedMapOf<String, TraktIds>()
    local.filter { !it.isMovie && (it.tmdbInt != null || it.traktId != null) &&
        (it.key in dirty || (it.key in managed && (full || it.key in discovered))) }
        .forEach { result[it.key] = TraktIds(tmdb = it.tmdbInt, trakt = it.traktId) }
    // An explicit unfollow retains history, so its unfinished history write still needs verification.
    sent.forEach { result.putIfAbsent(it.canonicalKey, TraktIds(tmdb = it.tmdbId, trakt = it.traktId)) }
    return result
}
