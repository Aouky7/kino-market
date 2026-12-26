package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import org.json.JSONArray
import org.json.JSONObject

/**
 * 追更用到的 Trakt 接口，全部集中在这里：Trakt 改接口只改这一个文件。
 * 只取关系与进度（追了什么、什么时候播），剧名海报一律走 TMDB（中文、可代理、可缓存）。
 */
internal object TraktApi : TraktEndpoints(TraktHttp::require)

private const val PAGE_SIZE = 100

internal open class TraktEndpoints(
    private val transport: suspend (String, String, Any?, Boolean) -> TraktHttp.Response,
) {
    private suspend fun request(method: String, path: String, body: Any? = null, auth: Boolean = true) =
        transport(method, path, body, auth)

    suspend fun lastActivities(): JSONObject =
        request("GET", "/sync/last_activities").requiredJson().also {
            if (it.optJSONObject("episodes") == null || it.optJSONObject("shows") == null)
                invalidTraktData("缺少账号活动信息")
        }

    /** Never publish a truncated list as authoritative: removals rely on the complete snapshot. */
    internal suspend fun pages(read: suspend (Int) -> TraktHttp.Response): List<JSONObject> {
        val result = ArrayList<JSONObject>()
        var expected: Int? = null
        var page = 1
        val firstRows = HashSet<String>()
        while (true) {
            if (page > 1000) invalidTraktData("分页超出可处理范围，未使用截断的列表")
            val response = read(page)
            val rows = response.array().requiredObjects()
            val count = response.pageCount
            if (count != null && (count < 0 || (expected != null && expected != count) ||
                        (count < page && !(page == 1 && count == 0 && rows.isEmpty()))))
                invalidTraktData("分页信息发生变化")
            if (count == null && expected != null) invalidTraktData("缺少完整分页信息")
            if (rows.isNotEmpty() && !firstRows.add(rows.first().toString())) invalidTraktData("服务器重复返回同一页")
            result.addAll(rows)
            // Some relays strip pagination headers. Request through an empty page, and
            // reject repeated pages rather than treating the first page as the full library.
            if (count != null && page > 1 && rows.isEmpty()) invalidTraktData("分页中途为空")
            if ((count == null && rows.isEmpty()) || (count != null && page >= count)) break
            if (rows.isEmpty()) invalidTraktData("分页中途为空")
            expected = count
            page++
        }
        return result
    }

    private suspend fun paged(path: String) = pages { page ->
        val separator = if ('?' in path) '&' else '?'
        request("GET", "$path${separator}page=$page&limit=$PAGE_SIZE")
    }

    private fun media(row: JSONObject, type: String): TraktMedia {
        val item = TraktMedia.fromJson(row.optJSONObject(type), isMovie = type == "movie")
        if (item == null || (item.ids.tmdb == null && item.ids.trakt == null))
            invalidTraktData("条目缺少 $type 身份")
        return item
    }

    suspend fun watchlist(): List<TraktMedia> = paged("/sync/watchlist").mapNotNull { row ->
        when (val type = row.optString("type")) {
            "show", "movie" -> media(row, type).copy(listedAt = parseInstant(row.optString("listed_at")))
            "season", "episode", "person" -> null
            else -> invalidTraktData("待看条目类型无效")
        }
    }

    /** An explicit remote unfollow in Koreplay removes the watchlist entry AND hides the show. */
    suspend fun hiddenCalendarShows(): List<TraktMedia> =
        paged("/users/hidden/calendar?type=show").map { media(it, "show") }

    /** 我的日历（看过的剧 + 待看里的剧，已去掉隐藏的）。[startDate] 为 UTC yyyy-MM-dd，[days] ≤ 33 */
    suspend fun myCalendar(startDate: String, days: Int): List<TraktCalendarItem> =
        request("GET", "/calendars/my/shows/$startDate/${days.coerceIn(1, 33)}").array().requiredObjects().mapNotNull { item ->
            val episode = item.optJSONObject("episode") ?: invalidTraktData("日历缺少分集")
            val show = media(item, "show")
            val aired = parseInstant(item.optString("first_aired")) ?: invalidTraktData("日历缺少有效播出时间")
            if (episode.optInt("season", -1) < 0 || episode.optInt("number") <= 0) invalidTraktData("日历季集号无效")
            TraktCalendarItem(
                firstAired = aired,
                season = episode.optInt("season"),
                number = episode.optInt("number"),
                episodeTitle = episode.optString("title").takeIf { it.isNotBlank() && it != "null" },
                show = show,
            )
        }

    /** 加进待看；返回 Trakt 没认出来的条数 */
    suspend fun addToWatchlist(ids: TraktIds, isMovie: Boolean): Int {
        val json = request("POST", "/sync/watchlist", itemsBody(ids, isMovie)).requiredJson()
        val missing = notFound(json)
        val type = if (isMovie) "movies" else "shows"
        if (missing == 0 && json.optJSONObject("added")?.optInt(type) != 1 &&
            json.optJSONObject("existing")?.optInt(type) != 1 &&
            watchlist().none { it.isMovie == isMovie && matches(it.ids, ids) })
            throw TraktException(409, "Trakt 未确认待看添加，已保留待同步操作")
        return missing
    }

    suspend fun removeFromWatchlist(ids: TraktIds, isMovie: Boolean) {
        val response = request("POST", "/sync/watchlist/remove", itemsBody(ids, isMovie)).requiredJson()
        // A 2xx response only means the request was accepted. Confirm the desired state before
        // allowing the caller to discard its durable outbox operation. This also catches proxies
        // or ID mismatches that return an empty/success response without changing the watchlist.
        val stillPresent = watchlist().any { item -> item.isMovie == isMovie && matches(item.ids, ids) }
        if (stillPresent && notFound(response) > 0) {
            throw TraktException(404, "Trakt 未能匹配目标内容，取消追更未确认；操作已保留待重试")
        }
        if (stillPresent)
            throw TraktException(
                409,
                "Trakt 待看列表仍包含这部内容，取消未确认；操作已保留待重试",
            )
    }

    /** 取消追更后，看过的剧也别再出现在「我的日历」里 */
    suspend fun hideFromCalendar(ids: TraktIds) {
        val response = request("POST", "/users/hidden/calendar", itemsBody(ids, isMovie = false)).requiredJson()
        if (response.optJSONObject("added")?.optInt("shows") != 1 &&
            response.optJSONObject("existing")?.optInt("shows") != 1 && hiddenCalendarShows().none { matches(it.ids, ids) })
            throw TraktException(409, "Trakt 未确认隐藏日历条目，已保留待同步操作")
    }

    suspend fun unhideFromCalendar(ids: TraktIds) {
        val response = request("POST", "/users/hidden/calendar/remove", itemsBody(ids, isMovie = false)).requiredJson()
        if (response.optJSONObject("deleted")?.optInt("shows") != 1 && hiddenCalendarShows().any { matches(it.ids, ids) })
            throw TraktException(409, "Trakt 未确认解除日历隐藏，已保留待同步操作")
    }

    /**
     * 一部剧的观看进度（不含特别篇）。[id] 为 Trakt id 或 slug（Trakt 的 /shows/{id} 不认 tmdb id）。
     * 返回 aired / completed / last_watched_at / seasons[].episodes[].completed / next_episode。
     */
    suspend fun progressSnapshot(ids: TraktIds): TraktProgressSnapshot {
        val resolved = if (ids.trakt != null || ids.slug != null) ids else ids.tmdb?.let { lookupByTmdb(it, false) }
        val id = resolved?.trakt?.toString() ?: resolved?.slug
            ?: throw TraktException(404, "无法解析 Trakt 剧集身份；已保留本机记录")
        return showProgress(id)
    }

    suspend fun showProgress(id: String): TraktProgressSnapshot {
        val response = request("GET", "/shows/$id/progress/watched?hidden=false&specials=false&count_specials=false")
        return TraktProgressSnapshot.parse(response.requiredJson(), id.toLongOrNull())
    }

    /**
     * 按名字搜剧 / 电影（公开接口，不用登录）。Trakt 会匹配中文译名和别名，「两京十五日」能直接搜到。
     * [isMovie] 为 null 时剧集和电影都搜。
     */
    suspend fun search(query: String, isMovie: Boolean?, limit: Int = 12): List<TraktMedia> {
        val type = when (isMovie) { true -> "movie"; false -> "show"; null -> "show,movie" }
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        return request("GET", "/search/$type?query=$q&limit=$limit", auth = false).array().requiredObjects().mapNotNull { item ->
            when (item.optString("type")) {
                "show" -> TraktMedia.fromJson(item.optJSONObject("show"), isMovie = false)
                "movie" -> TraktMedia.fromJson(item.optJSONObject("movie"), isMovie = true)
                else -> null
            }
        }
    }

    /** 用 tmdb id 查 Trakt 上的条目（拿到 trakt id / slug） */
    suspend fun lookupByTmdb(tmdb: Int, isMovie: Boolean, auth: Boolean = true): TraktIds? {
        val type = if (isMovie) "movie" else "show"
        // 搜索是公开接口：没登录 Trakt 也能查（只带 Client ID）
        val rows = request("GET", "/search/tmdb/$tmdb?type=$type", auth = auth).array().requiredObjects()
        if (rows.isEmpty()) return null
        val candidates = rows.filter { it.optString("type") == type }.map { media(it, type).ids }
            .filter { (it.tmdb == null || it.tmdb == tmdb) && (it.trakt != null || it.slug != null) }.distinct()
        // A malformed, ambiguous or mismatched response is not a confirmed "not indexed".
        return candidates.singleOrNull() ?: invalidTraktData("TMDB 查询未返回唯一匹配的 Trakt 身份")
    }

    /** 标记看过；[watchedAt] 为本机标记的时间。返回 Trakt 没认出来的条数 */
    suspend fun addHistory(ids: TraktIds, season: Int, episodes: List<Int>, watchedAt: Long?): Int {
        val at = watchedAt?.let { java.time.Instant.ofEpochMilli(it).toString() }
        val body = episodesBody(ids, season, episodes) { episode -> at?.let { episode.put("watched_at", it) } }
        return historyResult(request("POST", "/sync/history", body), "added")
    }

    /** 取消看过（删掉这几集的全部观看记录） */
    suspend fun removeHistory(ids: TraktIds, season: Int, episodes: List<Int>): Int {
        return historyResult(request("POST", "/sync/history/remove", episodesBody(ids, season, episodes) {}), "deleted")
    }

    private fun historyResult(response: TraktHttp.Response, action: String): Int {
        val json = response.requiredJson()
        if (json.optJSONObject(action)?.optInt("episodes", -1)?.takeIf { it >= 0 } == null)
            invalidTraktData("观看记录写入结果缺少集数")
        return notFound(json)
    }

    private fun episodesBody(ids: TraktIds, season: Int, episodes: List<Int>, decorate: (JSONObject) -> Unit): JSONObject {
        val list = JSONArray()
        episodes.distinct().sorted().forEach { number ->
            list.put(JSONObject().put("number", number).also(decorate))
        }
        val show = JSONObject()
            .put("ids", ids.toJson())
            .put("seasons", JSONArray().put(JSONObject().put("number", season).put("episodes", list)))
        return JSONObject().put("shows", JSONArray().put(show))
    }

    private fun itemsBody(ids: TraktIds, isMovie: Boolean): JSONObject =
        JSONObject().put(if (isMovie) "movies" else "shows", JSONArray().put(JSONObject().put("ids", ids.toJson())))

    private fun notFound(json: JSONObject): Int {
        val missing = json.optJSONObject("not_found") ?: return 0
        return (missing.optJSONArray("shows")?.length() ?: 0) + (missing.optJSONArray("movies")?.length() ?: 0) +
            (missing.optJSONArray("episodes")?.length() ?: 0) + (missing.optJSONArray("seasons")?.length() ?: 0)
    }

    private fun matches(actual: TraktIds, requested: TraktIds): Boolean =
        (requested.trakt != null && actual.trakt == requested.trakt) ||
            (requested.slug != null && actual.slug.equals(requested.slug, ignoreCase = true)) ||
            (requested.tmdb != null && actual.tmdb == requested.tmdb) ||
            (requested.imdb != null && actual.imdb.equals(requested.imdb, ignoreCase = true)) ||
            (requested.tvdb != null && actual.tvdb == requested.tvdb)
}
