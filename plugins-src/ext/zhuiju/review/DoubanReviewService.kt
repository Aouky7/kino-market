package com.github.tvbox.osc.mobile.ext.zhuiju.review

import android.util.Log
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** 9月18日，跨年补上年份 */
fun doubanReviewDateText(date: String): String {
    val match = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(date.trim()) ?: return date
    val year = match.groupValues[1].toIntOrNull() ?: 0
    val month = match.groupValues[2].toIntOrNull() ?: 0
    val day = match.groupValues[3].toIntOrNull() ?: 0
    return if (year == Calendar.getInstance().get(Calendar.YEAR)) "${month}月${day}日" else "${year}年${month}月${day}日"
}

/** 豆瓣用户 */
data class DoubanReviewUser(
    val id: String = "",
    val name: String = "",
    val avatar: String = "",
    val location: String = "",
) {
    companion object {
        fun fromJson(json: JSONObject) = DoubanReviewUser(
            id = json.optString("id"),
            name = json.optString("name"),
            avatar = json.optString("avatar"),
            location = json.optString("location"),
        )
    }
}

/** 星级：value 是十分制，starCount 是五星制 */
data class DoubanReviewRating(
    val value: Double = 0.0,
    val text: String = "",
    val count: Int = 0,
    val countText: String = "",
    val starCount: Int = 0,
    val max: Int = 5,
) {
    val isScore: Boolean get() = value > 0

    /** 力荐 / 推荐 / 还行 / 较差 / 很差 */
    val label: String
        get() = when (starCount) {
            5 -> "力荐"
            4 -> "推荐"
            3 -> "还行"
            2 -> "较差"
            1 -> "很差"
            else -> ""
        }

    companion object {
        fun fromJson(json: JSONObject): DoubanReviewRating {
            val value = json.optDouble("value", 0.0)
            val rawText = json.optString("text")
            return DoubanReviewRating(
                value = value,
                text = if (rawText.isEmpty() && value > 0) String.format(java.util.Locale.US, "%.1f", value) else rawText,
                count = json.optInt("count", 0),
                countText = json.optString("countText"),
                starCount = json.optInt("starCount", 0),
                max = json.optInt("max", 5).takeIf { it != 0 } ?: 5,
            )
        }
    }
}

/** 剧目信息（详情接口与搜索结果共用） */
data class DoubanReviewSubject(
    val id: String = "",
    val type: String = "tv",
    val title: String = "",
    val year: String = "",
    val poster: String = "",
    val cardSubtitle: String = "",
    val intro: String = "",
    val episodesInfo: String = "",
    val releaseDate: String = "",
    val isReleased: Boolean = true,
    val genres: List<String> = emptyList(),
    val rating: DoubanReviewRating = DoubanReviewRating(),
    val shortCommentCount: Int = 0,
    val shortCommentCountText: String = "",
    val reviewCount: Int = 0,
    val reviewCountText: String = "",
    val score: Double = 0.0,
) {
    val isMovie: Boolean get() = type == "movie"

    /** 评分人数：11.8万 / 978 */
    val ratingCountText: String
        get() = if (rating.countText.isNotEmpty()) "${rating.countText}人评" else ""

    /** 短评与剧评数量说明 */
    val countsText: String
        get() {
            val parts = mutableListOf<String>()
            val short = shortCommentCountText.ifEmpty { shortCommentCount.toString() }
            val long = reviewCountText.ifEmpty { reviewCount.toString() }
            if (shortCommentCount > 0) parts.add("短评 $short")
            if (reviewCount > 0) parts.add("剧评 $long")
            return parts.joinToString(" · ")
        }

    companion object {
        fun fromJson(json: JSONObject): DoubanReviewSubject {
            val type = json.optString("type").ifEmpty { "tv" }
            return DoubanReviewSubject(
                id = json.optString("id"),
                type = type,
                title = json.optString("title"),
                year = json.optString("year"),
                poster = json.optString("poster"),
                cardSubtitle = json.optString("cardSubtitle"),
                intro = json.optString("intro"),
                episodesInfo = json.optString("episodesInfo"),
                releaseDate = json.optString("releaseDate"),
                isReleased = json.optBoolean("isReleased", true) || !json.has("isReleased"),
                genres = json.optJSONArray("genres")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty(),
                rating = json.optJSONObject("rating")?.let(DoubanReviewRating::fromJson) ?: DoubanReviewRating(),
                shortCommentCount = json.optInt("shortCommentCount", 0),
                shortCommentCountText = json.optString("shortCommentCountText"),
                reviewCount = json.optInt("reviewCount", 0),
                reviewCountText = json.optString("reviewCountText"),
                score = json.optDouble("score", 0.0),
            )
        }
    }
}

/** 一条剧评（长评），列表里没有 content */
data class DoubanReviewItem(
    val id: String = "",
    val title: String = "",
    val abstract: String = "",
    val content: String = "",
    val contentHtml: String = "",
    val createTime: String = "",
    val date: String = "",
    val rating: DoubanReviewRating = DoubanReviewRating(),
    val usefulCount: Int = 0,
    val commentsCount: Int = 0,
    val resharesCount: Int = 0,
    val readCount: Int = 0,
    val user: DoubanReviewUser = DoubanReviewUser(),
    val photos: List<String> = emptyList(),
    val subjectId: String = "",
    val subjectTitle: String = "",
    val spoiler: Boolean = false,
    val url: String = "",
) {
    val dateText: String
        get() = doubanReviewDateText(date.ifEmpty { createTime })

    /** 有用 106 · 回复 15 · 转发 3 */
    val statsText: String
        get() {
            val parts = mutableListOf<String>()
            if (commentsCount > 0) parts.add("回复 $commentsCount")
            if (usefulCount > 0) parts.add("有用 $usefulCount")
            if (resharesCount > 0) parts.add("转发 $resharesCount")
            return parts.joinToString(" · ")
        }

    companion object {
        fun fromJson(json: JSONObject): DoubanReviewItem {
            val subject = json.optJSONObject("subject")
            return DoubanReviewItem(
                id = json.optString("id"),
                title = json.optString("title"),
                abstract = json.optString("abstract"),
                content = json.optString("content"),
                contentHtml = json.optString("contentHtml"),
                createTime = json.optString("createTime"),
                date = json.optString("date"),
                rating = json.optJSONObject("rating")?.let(DoubanReviewRating::fromJson) ?: DoubanReviewRating(),
                usefulCount = json.optInt("usefulCount", 0),
                commentsCount = json.optInt("commentsCount", 0),
                resharesCount = json.optInt("resharesCount", 0),
                readCount = json.optInt("readCount", 0),
                user = json.optJSONObject("user")?.let(DoubanReviewUser::fromJson) ?: DoubanReviewUser(),
                photos = json.optJSONArray("photos")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty(),
                subjectId = subject?.optString("id").orEmpty(),
                subjectTitle = subject?.optString("title").orEmpty(),
                spoiler = json.optBoolean("spoiler", false),
                url = json.optString("url"),
            )
        }
    }
}

/** 剧评回复 */
data class DoubanReviewComment(
    val id: String = "",
    val text: String = "",
    val createTime: String = "",
    val date: String = "",
    val voteCount: Int = 0,
    val user: DoubanReviewUser = DoubanReviewUser(),
) {
    val dateText: String
        get() = doubanReviewDateText(date.ifEmpty { createTime })

    /** 9月18日 · 河北 */
    val metaText: String
        get() {
            val stamp = dateText
            if (stamp.isEmpty()) return user.location
            if (user.location.isEmpty()) return stamp
            return "$stamp · ${user.location}"
        }

    companion object {
        fun fromJson(json: JSONObject) = DoubanReviewComment(
            id = json.optString("id"),
            text = json.optString("text"),
            createTime = json.optString("createTime"),
            date = json.optString("date"),
            voteCount = json.optInt("voteCount", 0),
            user = json.optJSONObject("user")?.let(DoubanReviewUser::fromJson) ?: DoubanReviewUser(),
        )
    }
}

/** 分页结果基类字段 */
data class DoubanShortComment(
    val id: String = "",
    val comment: String = "",
    val createTime: String = "",
    val date: String = "",
    val rating: DoubanReviewRating = DoubanReviewRating(),
    val voteCount: Int = 0,
    val user: DoubanReviewUser = DoubanReviewUser(),
    val status: String = "",
    val ipLocation: String = "",
    val url: String = "",
) {
    val dateText: String
        get() = doubanReviewDateText(date.ifEmpty { createTime })

    val metaText: String
        get() {
            val location = user.location.ifEmpty { ipLocation }
            if (dateText.isEmpty()) return location
            if (location.isEmpty()) return dateText
            return "$dateText · $location"
        }

    companion object {
        fun fromJson(json: JSONObject) = DoubanShortComment(
            id = json.optString("id"),
            comment = json.optString("comment"),
            createTime = json.optString("createTime"),
            date = json.optString("date"),
            rating = json.optJSONObject("rating")?.let(DoubanReviewRating::fromJson) ?: DoubanReviewRating(),
            voteCount = json.optInt("voteCount", 0),
            user = json.optJSONObject("user")?.let(DoubanReviewUser::fromJson) ?: DoubanReviewUser(),
            status = json.optString("status"),
            ipLocation = json.optString("ipLocation"),
            url = json.optString("url"),
        )
    }
}

data class DoubanShortCommentPage(
    val items: List<DoubanShortComment> = emptyList(),
    val total: Int = 0,
    val totalText: String = "",
    val hasMore: Boolean = false,
    val start: Int = 0,
) {
    val countText: String get() = totalText.ifEmpty { total.toString() }

    companion object {
        fun fromJson(json: JSONObject) = DoubanShortCommentPage(
            items = json.optJSONArray("items")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanShortComment::fromJson) } }
                .orEmpty(),
            total = json.optInt("total", 0),
            totalText = json.optString("totalText"),
            hasMore = json.optBoolean("hasMore", false),
            start = json.optInt("start", 0),
        )
    }
}

data class DoubanReviewPage(
    val items: List<DoubanReviewItem> = emptyList(),
    val total: Int = 0,
    val totalText: String = "",
    val hasMore: Boolean = false,
    val start: Int = 0,
) {
    val countText: String get() = totalText.ifEmpty { total.toString() }

    companion object {
        fun fromJson(json: JSONObject) = DoubanReviewPage(
            items = json.optJSONArray("items")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanReviewItem::fromJson) } }
                .orEmpty(),
            total = json.optInt("total", 0),
            totalText = json.optString("totalText"),
            hasMore = json.optBoolean("hasMore", false),
            start = json.optInt("start", 0),
        )
    }
}

data class DoubanReviewCommentPage(
    val items: List<DoubanReviewComment> = emptyList(),
    val total: Int = 0,
    val totalText: String = "",
    val hasMore: Boolean = false,
    val start: Int = 0,
) {
    val countText: String get() = totalText.ifEmpty { total.toString() }

    companion object {
        fun fromJson(json: JSONObject) = DoubanReviewCommentPage(
            items = json.optJSONArray("items")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanReviewComment::fromJson) } }
                .orEmpty(),
            total = json.optInt("total", 0),
            totalText = json.optString("totalText"),
            hasMore = json.optBoolean("hasMore", false),
            start = json.optInt("start", 0),
        )
    }
}

/** 条目匹配结果 */
data class DoubanReviewSearchResult(
    val matched: DoubanReviewSubject?,
    val candidates: List<DoubanReviewSubject>,
) {
    companion object {
        fun fromJson(json: JSONObject) = DoubanReviewSearchResult(
            matched = json.optJSONObject("matched")?.let(DoubanReviewSubject::fromJson),
            candidates = json.optJSONArray("candidates")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanReviewSubject::fromJson) } }
                .orEmpty(),
        )
    }
}

/** 剧评数据：本地直连豆瓣（DoubanLocal），不再依赖自建服务 */
object DoubanReviewService {

    private const val TAG = "DoubanReview"

    private suspend fun call(path: String, block: suspend () -> JSONObject): JSONObject? = try {
        block().takeIf { it.optBoolean("ok", false) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$path 请求失败: ${e.message}")
        null
    }

    /** 按标题匹配豆瓣条目（本地打分） */
    suspend fun search(keyword: String, year: String? = null, isMovie: Boolean? = null, limit: Int = 8): DoubanReviewSearchResult? {
        val text = keyword.trim()
        if (text.isEmpty()) return null
        val data = call("/search") { DoubanLocal.search(text, year, isMovie, limit) } ?: return null
        return DoubanReviewSearchResult.fromJson(data)
    }

    /** 条目详情（评分、简介、短评/剧评数量） */
    suspend fun subject(id: String, type: String? = null): DoubanReviewSubject? {
        val text = id.trim()
        if (text.isEmpty()) return null
        val data = call("/subject") { DoubanLocal.subject(text, type) } ?: return null
        return DoubanReviewSubject.fromJson(data)
    }

    /** 短评列表（豆瓣热门序） */
    suspend fun interests(id: String, type: String? = null, start: Int = 0, count: Int = 20): DoubanShortCommentPage? {
        val text = id.trim()
        if (text.isEmpty()) return null
        val data = call("/interests") { DoubanLocal.interests(text, type, start, count, "hot") } ?: return null
        return DoubanShortCommentPage.fromJson(data)
    }

    /** 剧评列表（豆瓣热门序） */
    suspend fun reviews(id: String, type: String? = null, start: Int = 0, count: Int = 20): DoubanReviewPage? {
        val text = id.trim()
        if (text.isEmpty()) return null
        val data = call("/reviews") { DoubanLocal.reviews(text, type, start, count) } ?: return null
        return DoubanReviewPage.fromJson(data)
    }

    /** 剧评全文 */
    suspend fun review(id: String): DoubanReviewItem? {
        val text = id.trim()
        if (text.isEmpty()) return null
        val data = call("/review") { DoubanLocal.review(text) } ?: return null
        return DoubanReviewItem.fromJson(data)
    }

    /** 剧评的回复 */
    suspend fun comments(reviewId: String, start: Int = 0, count: Int = 20): DoubanReviewCommentPage? {
        val text = reviewId.trim()
        if (text.isEmpty()) return null
        val data = call("/review/comments") { DoubanLocal.reviewComments(text, start, count) } ?: return null
        return DoubanReviewCommentPage.fromJson(data)
    }

    /** 探活，用于设置页测试豆瓣连通性 */
    suspend fun ping(): Boolean = DoubanLocal.ping()
}

/** 用户确认过的豆瓣匹配，key 为 sourceKey:vodId */
object DoubanReviewMatchStore {

    private const val STORAGE_KEY = "douban_review_matches"

    private fun readAll(): MutableMap<String, JSONObject> = try {
        val obj = JSONObject(Hawk.get(STORAGE_KEY, "{}"))
        val map = mutableMapOf<String, JSONObject>()
        obj.keys().forEach { key -> obj.optJSONObject(key)?.let { map[key] = it } }
        map
    } catch (e: Exception) {
        mutableMapOf()
    }

    private fun writeAll(all: Map<String, JSONObject>) {
        val obj = JSONObject()
        all.forEach { (key, value) -> obj.put(key, value) }
        Hawk.put(STORAGE_KEY, obj.toString())
    }

    private fun keyOf(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

    fun get(sourceKey: String?, vodId: String): DoubanReviewSubject? {
        if (vodId.isEmpty()) return null
        val raw = readAll()[keyOf(sourceKey, vodId)] ?: return null
        return runCatching {
            DoubanReviewSubject(
                id = raw.optString("subjectId"),
                type = raw.optString("type").ifEmpty { "tv" },
                title = raw.optString("title"),
                poster = raw.optString("poster"),
                year = raw.optString("year"),
            )
        }.getOrNull()?.takeIf { it.id.isNotEmpty() }
    }

    fun save(sourceKey: String?, vodId: String, subject: DoubanReviewSubject) {
        if (vodId.isEmpty() || subject.id.isEmpty()) return
        val all = readAll()
        all[keyOf(sourceKey, vodId)] = JSONObject()
            .put("subjectId", subject.id)
            .put("type", subject.type)
            .put("title", subject.title)
            .put("poster", subject.poster)
            .put("year", subject.year)
            .put("savedAt", System.currentTimeMillis())
        writeAll(all)
    }

    fun remove(sourceKey: String?, vodId: String) {
        if (vodId.isEmpty()) return
        val all = readAll()
        if (all.remove(keyOf(sourceKey, vodId)) == null) return
        writeAll(all)
    }
}

private fun JSONArray?.orEmpty(): JSONArray = this ?: JSONArray()
