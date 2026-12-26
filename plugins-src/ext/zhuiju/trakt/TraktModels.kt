package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** TMDB movie and TV identifiers are separate namespaces. Retain legacy TV keys. */
internal fun traktKey(tmdb: Int, movie: Boolean): String = if (movie) "tmdb:movie:$tmdb" else "tmdb:$tmdb"

internal fun migrateTraktKey(key: String, movie: Boolean): String =
    if (movie && key.startsWith("tmdb:")) key.substringAfter("tmdb:").toIntOrNull()?.let { traktKey(it, true) } ?: key else key

/** Trakt 的统一 ID 组；跨服务靠 tmdb 关联 */
data class TraktIds(
    val trakt: Long? = null,
    val slug: String? = null,
    val tmdb: Int? = null,
    val imdb: String? = null,
    val tvdb: Int? = null,
) {
    /** 推给 Trakt 时带上已知的全部 ID，Trakt 自己挑能匹配的 */
    fun toJson(): JSONObject = JSONObject().apply {
        trakt?.let { put("trakt", it) }
        slug?.let { put("slug", it) }
        tmdb?.let { put("tmdb", it) }
        imdb?.let { put("imdb", it) }
        tvdb?.let { put("tvdb", it) }
    }

    companion object {
        fun fromJson(json: JSONObject?): TraktIds {
            if (json == null) return TraktIds()
            fun long(name: String) = if (json.has(name) && !json.isNull(name)) json.optLong(name).takeIf { it > 0 } else null
            fun int(name: String) = if (json.has(name) && !json.isNull(name)) json.optInt(name).takeIf { it > 0 } else null
            fun str(name: String) = json.optString(name).takeIf { it.isNotBlank() && it != "null" }
            return TraktIds(long("trakt"), str("slug"), int("tmdb"), str("imdb"), int("tvdb"))
        }
    }
}

/** 一部剧或一部电影 */
data class TraktMedia(
    val isMovie: Boolean,
    val title: String,
    val year: Int?,
    val ids: TraktIds,
    /** 待看列表中这次添加的时间；日历和搜索结果没有此值。 */
    val listedAt: Long? = null,
) {
    /** 和本地追更条目同一套身份键（zhuijuFollowKey 里 tmdb 优先） */
    val followKey: String? get() = ids.tmdb?.let { traktKey(it, isMovie) }

    companion object {
        fun fromJson(json: JSONObject?, isMovie: Boolean): TraktMedia? {
            json ?: return null
            return TraktMedia(
                isMovie = isMovie,
                title = json.optString("title"),
                year = json.optInt("year").takeIf { it > 0 },
                ids = TraktIds.fromJson(json.optJSONObject("ids")),
            )
        }
    }
}

/** 「我的日历」里的一集 */
data class TraktCalendarItem(
    /** 播出时间（UTC 毫秒） */
    val firstAired: Long,
    val season: Int,
    val number: Int,
    val episodeTitle: String?,
    val show: TraktMedia,
)

/** 已连接的 Trakt 账号 */
data class TraktUser(
    val username: String,
    val name: String?,
    val avatar: String?,
    val vip: Boolean,
    /** 待看列表上限（来自 /users/settings 的 limits，不写死） */
    val watchlistLimit: Int?,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: username

    fun toJson(): JSONObject = JSONObject()
        .put("username", username)
        .put("name", name ?: "")
        .put("avatar", avatar ?: "")
        .put("vip", vip)
        .put("watchlistLimit", watchlistLimit ?: -1)

    companion object {
        fun fromJson(json: JSONObject): TraktUser = TraktUser(
            username = json.optString("username"),
            name = json.optString("name").takeIf { it.isNotBlank() },
            avatar = json.optString("avatar").takeIf { it.isNotBlank() },
            vip = json.optBoolean("vip"),
            watchlistLimit = json.optInt("watchlistLimit", -1).takeIf { it > 0 },
        )

        /** GET /users/settings 的返回 */
        fun fromSettings(json: JSONObject): TraktUser {
            val user = json.optJSONObject("user") ?: JSONObject()
            val avatar = user.optJSONObject("images")?.optJSONObject("avatar")?.optString("full")
                ?.takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("http")) it else "https://$it" }
            val limit = json.optJSONObject("limits")?.optJSONObject("watchlist")?.optInt("item_count", -1) ?: -1
            return TraktUser(
                username = user.optString("username").ifBlank { user.optJSONObject("ids")?.optString("slug").orEmpty() },
                name = user.optString("name").takeIf { it.isNotBlank() && it != "null" },
                avatar = avatar,
                vip = user.optBoolean("vip") || user.optBoolean("vip_ep"),
                watchlistLimit = limit.takeIf { it > 0 },
            )
        }
    }
}

/** 访问令牌；刷新令牌每次刷新都会轮换，必须整组替换 */
data class TraktTokens(
    val access: String,
    val refresh: String,
    /** 过期时间（毫秒） */
    val expiresAt: Long,
) {
    fun toJson(): JSONObject = JSONObject().put("access", access).put("refresh", refresh).put("expiresAt", expiresAt)

    companion object {
        fun fromJson(json: JSONObject): TraktTokens? {
            val access = json.optString("access")
            val refresh = json.optString("refresh")
            if (access.isBlank() || refresh.isBlank() || access == "null" || refresh == "null") return null
            return TraktTokens(access, refresh, json.optLong("expiresAt"))
        }

        /** /oauth/token、/oauth/device/token 的返回 */
        fun fromTokenResponse(json: JSONObject): TraktTokens? {
            val access = json.optString("access_token")
            val refresh = json.optString("refresh_token")
            if (access.isBlank() || access == "null") return null
            val created = json.optLong("created_at", System.currentTimeMillis() / 1000)
            val expiresIn = json.optLong("expires_in", 86_400)
            if (created <= 0 || expiresIn <= 0 || created > Long.MAX_VALUE / 1000 - expiresIn) return null
            return TraktTokens(access, refresh.takeUnless { it == "null" }.orEmpty(), (created + expiresIn) * 1000)
        }
    }
}

internal fun parseInstant(text: String?): Long? =
    text?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** Accept only the registered redirect endpoint or the exact native callback. */
internal fun traktCallbackAllowed(raw: String): Boolean {
    val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return false
    if (uri.rawUserInfo != null || uri.isOpaque) return false
    return when {
        uri.scheme.equals("https", true) -> {
            val expected = java.net.URI(TraktConfig.REDIRECT_URI)
            uri.host.equals(expected.host, true) && uri.port in listOf(-1, 443) && uri.rawPath == expected.rawPath
        }
        uri.scheme.equals("koreplay", true) || uri.scheme.equals("koreplay-debug", true) ->
            uri.host.equals("trakt", true) && uri.port == -1 && uri.rawPath == "/callback"
        else -> false
    }
}

internal fun traktActivationUrl(value: String): String {
    val uri = runCatching { java.net.URI(value) }.getOrNull()
    return value.takeIf {
        uri != null && uri.scheme.equals("https", true) && uri.rawUserInfo == null &&
            uri.port in listOf(-1, 443) && uri.host?.lowercase() in setOf("trakt.tv", "auth.trakt.tv") &&
            uri.rawPath.trimEnd('/') == "/activate"
    } ?: "https://trakt.tv/activate"
}
