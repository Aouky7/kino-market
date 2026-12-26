package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import org.json.JSONArray
import org.json.JSONObject

internal data class TraktOp(
    val id: String,
    val action: String,
    val key: String,
    val tmdbId: Int?,
    val traktId: Long? = null,
    val isMovie: Boolean,
    val title: String,
    val year: String,
    val at: Long,
    val attempts: Int = 0,
    val error: String? = null,
    val blocked: Boolean = false,
    /** Mutation may already have reached Trakt. Read back instead of blindly posting history again. */
    val verify: Boolean = false,
    val submittedAt: Long = 0,
    /** 标记看过 / 取消看过用 */
    val season: Int = 0,
    val episodes: List<Int> = emptyList(),
) {
    val isEpisode get() = action == WATCH || action == UNWATCH
    val canonicalKey get() = tmdbId?.let { traktKey(it, isMovie) } ?: key
    fun matches(otherKey: String) = key == otherKey || canonicalKey == otherKey
    fun sameItem(other: TraktOp) = isMovie == other.isMovie && (matches(other.key) || matches(other.canonicalKey))

    fun afterRestore() = copy(blocked = true, verify = isEpisode, attempts = maxOf(1, attempts),
        error = "备份中的操作尚未重放；请核对 Trakt 后选择重试或放弃")

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("action", action).put("key", key).put("tmdbId", tmdbId ?: -1).put("traktId", traktId ?: -1)
        .put("isMovie", isMovie).put("title", title).put("year", year).put("at", at)
        .put("attempts", attempts).put("error", error ?: "").put("blocked", blocked)
        .put("verify", verify).put("submittedAt", submittedAt)
        .put("season", season).put("episodes", JSONArray(episodes))

    companion object {
        const val FOLLOW = "follow"
        const val UNFOLLOW = "unfollow"
        const val WATCH = "watch"
        const val UNWATCH = "unwatch"

        fun fromJson(json: JSONObject) = TraktOp(
            id = json.optString("id"),
            action = json.optString("action"),
            key = migrateTraktKey(json.optString("key"), json.optBoolean("isMovie")),
            tmdbId = json.optInt("tmdbId", -1).takeIf { it > 0 },
            traktId = json.optLong("traktId", -1).takeIf { it > 0 },
            isMovie = json.optBoolean("isMovie"),
            title = json.optString("title"),
            year = json.optString("year"),
            at = json.optLong("at"),
            attempts = json.optInt("attempts"),
            error = json.optString("error").takeIf { it.isNotBlank() },
            blocked = json.optBoolean("blocked"),
            verify = json.optBoolean("verify"),
            submittedAt = json.optLong("submittedAt"),
            season = json.optInt("season"),
            episodes = json.optJSONArray("episodes")?.let { arr -> (0 until arr.length()).map { arr.optInt(it) }.filter { it > 0 } }.orEmpty(),
        )
    }
}
