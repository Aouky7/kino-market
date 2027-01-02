package com.github.tvbox.osc.mobile.ext.zhuiju.review

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class DoubanHttpException(val status: Int, message: String) : Exception(message)

/**
 * 豆瓣本地引擎：由原 douban-review 服务端（server.js v1.2.0）移植，App 直接请求豆瓣，不再需要自建服务。
 * rexxar 免签名通道优先，失败转 frodo（HMAC-SHA1 签名）；输出 JSON 与原服务端字段一致。
 */
object DoubanLocal {

    private const val REXXAR_BASE = "https://m.douban.com/rexxar/api/v2"
    private const val FRODO_BASE = "https://frodo.douban.com/api/v2"
    private const val FRODO_SIGN_KEY = "bf7dddc7c9cfe6f7"
    private const val APIKEY = "0dad551ec0f84ed02907ff5c42e8ec70"
    private const val UDID = "f489df3e8237b483ff49264beb0dd9ecd81a5e9f"
    private const val DOUBAN_UDID = "bbd65fdc5db2716268b95c70ea8e5097e3a37ce4"
    private const val CHANNEL = "Xiaomi_Market"
    private const val LOC_ID = "108288"
    private const val MATCH_THRESHOLD = 160.0
    private val CHANNELS = listOf("rexxar", "frodo")

    const val USER_AGENT =
        "Rexxar-Core/0.1.3 api-client/1 com.douban.frodo/7.127.0(355) Android/32  " +
            "udid/f489df3e8237b483ff49264beb0dd9ecd81a5e9f  " +
            "douban_udid/bbd65fdc5db2716268b95c70ea8e5097e3a37ce4 model/BVL-AN00 brand/HONOR  " +
            "rom/android  network/wifi  platform/mobile  foldable/0 nd/1 product/Bvlgari vendor/HONOR  " +
            "Rexxar/1.2.151  platform/mobile 1.2.151"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    // ==================== 缓存 ====================

    private class Entry(val value: JSONObject, val expires: Long)

    private val cache = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > 300
    }

    /** 只浅拷贝顶层键值，避免每次命中对整页做 stringify + 深解析；嵌套数组/对象按只读共享 */
    private fun shallowCopy(obj: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out.put(key, obj.opt(key))
        }
        return out
    }

    /** 缓存持有发布后不原地修改的顶层快照；每次返回新的顶层浅拷贝供调用方增删字段 */
    private suspend fun cached(key: String, ttlSeconds: Int, loader: suspend () -> JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            synchronized(cache) {
                val hit = cache[key]
                if (hit != null && hit.expires > now) return@withContext shallowCopy(hit.value)
            }
            val value = loader()
            storeInCache(key, value, ttlSeconds)
            shallowCopy(value)
        }

    private fun storeInCache(key: String, value: JSONObject, ttlSeconds: Int) {
        val snapshot = shallowCopy(value)
        synchronized(cache) { cache[key] = Entry(snapshot, System.currentTimeMillis() + ttlSeconds * 1000L) }
    }

    // ==================== 豆瓣请求 ====================

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** _sig 覆盖实际请求路径，frodo 要带 /api/v2 前缀 */
    private fun sign(path: String, ts: String): String {
        val message = "GET&${enc("/api/v2$path")}&$ts"
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(FRODO_SIGN_KEY.toByteArray(), "HmacSHA1"))
        return Base64.encodeToString(mac.doFinal(message.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun buildUrl(channel: String, path: String, query: Map<String, Any?>): String {
        val params = LinkedHashMap<String, String>()
        query.forEach { (k, v) -> val s = v?.toString().orEmpty(); if (s.isNotEmpty()) params[k] = s }
        val base = if (channel == "frodo") {
            params["apikey"] = APIKEY
            params["udid"] = UDID
            params["douban_udid"] = DOUBAN_UDID
            params["channel"] = CHANNEL
            params["os_rom"] = "android"
            params["rom"] = "android"
            params["timezone"] = "Asia/Shanghai"
            params["loc_id"] = LOC_ID
            val ts = (System.currentTimeMillis() / 1000).toString()
            params["_sig"] = sign(path, ts)
            params["_ts"] = ts
            FRODO_BASE
        } else REXXAR_BASE
        val qs = params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        return if (qs.isEmpty()) "$base$path" else "$base$path?$qs"
    }

    private fun getJson(url: String, referer: String): JSONObject {
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Referer", referer)
            .get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body()?.string().orEmpty()
            val code = response.code()
            when {
                code == 404 -> throw DoubanHttpException(404, "豆瓣没有这个条目或没有该内容")
                code == 403 || code == 418 -> throw DoubanHttpException(502, "豆瓣拒绝了请求（$code）")
                !response.isSuccessful -> throw DoubanHttpException(502, "豆瓣返回 $code")
            }
            return try {
                JSONObject(body)
            } catch (e: Exception) {
                throw DoubanHttpException(502, "豆瓣返回不是合法 JSON")
            }
        }
    }

    private fun refererFor(type: String, id: String) =
        if (type.isBlank() || id.isBlank()) "https://m.douban.com/" else "https://m.douban.com/$type/$id/"

    /** 按通道顺序请求，404 不再换通道 */
    private suspend fun doubanJson(
        path: String,
        query: Map<String, Any?> = emptyMap(),
        type: String = "",
        id: String = "",
    ): Pair<JSONObject, String> = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (channel in CHANNELS) {
            try {
                return@withContext getJson(buildUrl(channel, path, query), refererFor(type, id)) to channel
            } catch (e: CancellationException) {
                throw e
            } catch (e: DoubanHttpException) {
                last = e
                if (e.status == 404) break
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: DoubanHttpException(502, "豆瓣接口不可用")
    }

    // ==================== 文本与字段规整 ====================

    private fun JSONObject?.s(key: String): String {
        if (this == null || !has(key) || isNull(key)) return ""
        return opt(key)?.toString()?.trim().orEmpty()
    }

    private fun JSONObject?.o(key: String): JSONObject? = this?.optJSONObject(key)
    private fun JSONObject?.a(key: String): JSONArray? = this?.optJSONArray(key)
    private fun toInt(value: String, fallback: Int = 0): Int =
        parsePaginationInt(value, fallback) ?: fallback
    private fun JSONObject?.i(key: String): Int = toInt(s(key))

    private val ENTITIES = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"",
        "&apos;" to "'", "&mdash;" to "—", "&hellip;" to "…",
    )

    fun stripTags(value: String): String {
        val raw = value.trim()
        if (raw.isEmpty()) return ""
        return raw
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
            .replace(Regex("&[a-z]+;", RegexOption.IGNORE_CASE)) { m -> ENTITIES[m.value.lowercase()] ?: m.value }
            .replace(Regex("\\r\\n?"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun oneLine(value: String): String = stripTags(value).replace(Regex("\\s*\\n+\\s*"), " ").trim()

    private fun pickImage(vararg values: String): String = values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun formatCount(count: Int): String = when {
        count <= 0 -> ""
        count >= 10000 -> String.format(Locale.US, "%.1f万", count / 10000.0)
        else -> count.toString()
    }

    private fun dateOf(value: String) = Regex("(\\d{4}-\\d{2}-\\d{2})").find(value)?.value.orEmpty()
    private fun yearOf(value: String) = Regex("\\d{4}").find(value)?.value.orEmpty()
    private fun typeFromUri(uri: String) = Regex("douban\\.com/(movie|tv|show)/").find(uri)?.groupValues?.get(1).orEmpty()

    fun normalizeType(value: String): String = when (value.trim().lowercase()) {
        "movie", "电影" -> "movie"
        "tv", "剧集", "电视剧", "series" -> "tv"
        "show", "综艺" -> "show"
        else -> ""
    }

    /** 字符串数组或 {name}/{title} 对象数组 → 字符串数组 */
    private fun strList(arr: JSONArray?, max: Int = Int.MAX_VALUE): JSONArray {
        val out = JSONArray()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            if (out.length() >= max) break
            val v = arr.opt(i)
            val t = when {
                v is JSONObject -> oneLine(v.s("name").ifEmpty { v.s("title") })
                v == null || v == JSONObject.NULL -> ""
                else -> oneLine(v.toString())
            }
            if (t.isNotEmpty()) out.put(t)
        }
        return out
    }

    private fun rating(r: JSONObject?): JSONObject? {
        if (r == null) return null
        val value = r.optDouble("value", 0.0).let { if (it.isNaN()) 0.0 else it }
        val count = r.i("count")
        return JSONObject()
            .put("value", value)
            .put("text", if (value > 0) String.format(Locale.US, "%.1f", value) else "")
            .put("count", count)
            .put("countText", formatCount(count))
            .put("starCount", r.i("star_count"))
            .put("max", toInt(r.s("max"), 5))
    }

    private fun user(u: JSONObject?): JSONObject? {
        if (u == null) return null
        val id = u.s("id").ifEmpty { u.s("uid") }
        val name = oneLine(u.s("name"))
        if (id.isEmpty() && name.isEmpty()) return null
        return JSONObject().put("id", id).put("name", name).put("avatar", u.s("avatar"))
            .put("url", u.s("url")).put("location", u.o("loc").s("name"))
    }

    private fun page(json: JSONObject, start: Int, size: Int, total: Int, items: JSONArray, channel: String) = json
        .put("ok", true).put("channel", channel).put("start", start).put("count", items.length())
        .put("total", total).put("totalText", formatCount(total)).put("hasMore", start + size < total).put("items", items)

    private data class RawCollectionRange(
        val json: JSONObject,
        val rows: JSONArray,
        val total: Int,
        val hasMore: Boolean,
        val channel: String,
    )

    /** Keep page-number callers aligned even when an endpoint caps a requested raw range. */
    private suspend fun collectionRange(
        path: String,
        query: Map<String, Any?>,
        arrayKey: String,
        start: Int,
        count: Int,
        type: String = "",
    ): RawCollectionRange {
        var first: JSONObject? = null
        var channel = ""
        val range = loadOffsetRange(start, count) { offset, limit ->
            val (json, sourceChannel) = doubanJson(path, query + mapOf("start" to offset, "count" to limit.coerceAtMost(30)), type = type)
            if (first == null) first = json
            channel = sourceChannel
            val rows = json.a(arrayKey) ?: throw DoubanHttpException(502, "豆瓣分页缺少 $arrayKey")
            OffsetPageChunk(
                (0 until rows.length()).map { rows.opt(it) ?: JSONObject.NULL },
                parsePaginationInt(json.s("total"))?.takeIf { it >= 0 && (rows.length() == 0 || it > 0) },
            )
        }
        return RawCollectionRange(
            first ?: JSONObject(), JSONArray(range.items),
            range.total ?: (start + range.items.size), range.hasMore, channel,
        )
    }

    // ==================== 条目匹配算法 ====================

    private val NOISE_BRACKET = Regex("[\\[【(（<《][^\\]】)）>》]*(臻彩|真采|真彩)[^\\]】)）>》]*[\\]】)）>》]")
    private val NOISE_WORDS = Regex("\\s*(4k|1080p|720p|2160p|蓝光|超清|高清|国语|粤语|中字|双字|完结|全集|抢先版|臻彩|真采|真彩)\\s*", RegexOption.IGNORE_CASE)
    private val MATCH_STRIP = Regex("[\\s\\p{P}\\p{S}·，。！？：；、‘’“”《》【】（）()\\[\\]<>_-]+")

    fun cleanSearchKeyword(value: String): String =
        value.trim().replace(NOISE_BRACKET, " ").replace(NOISE_WORDS, " ").replace(Regex("\\s+"), " ").trim()

    private fun normalizeMatchText(value: String) = cleanSearchKeyword(value).replace(MATCH_STRIP, "").lowercase().trim()

    private fun suggestionScore(keyword: String, title: String, index: Int): Double = when {
        title.isEmpty() -> -1000.0 - index
        title == keyword -> 300.0 - index
        title.startsWith(keyword) || keyword.startsWith(title) -> 220.0 - index
        title.contains(keyword) || keyword.contains(title) -> 160.0 - index
        else -> keyword.commonPrefixWith(title).length * 10.0 - index
    }

    suspend fun search(wd: String, year: String?, isMovie: Boolean?, limit: Int): JSONObject {
        return withContext(Dispatchers.IO) {
        val keyword = wd.trim()
        val size = limit.coerceIn(1, 20)
        if (keyword.isEmpty()) return@withContext JSONObject().put("ok", true).put("candidates", JSONArray())
        val clean = cleanSearchKeyword(keyword)
        val payload = cached("search:$clean", 300) {
            doubanJson("/search/suggestion", mapOf("q" to clean, "loc_id" to LOC_ID, "start" to 0, "count" to 20)).first
        }
        val normKeyword = normalizeMatchText(clean)
        val targetYear = year?.trim()?.toIntOrNull()
        val scored = mutableListOf<JSONObject>()
        val cards = payload.a("cards") ?: JSONArray()
        for (index in 0 until cards.length()) {
            val card = cards.optJSONObject(index) ?: continue
            if (card.s("layout") != "subject") continue
            val target = card.o("target") ?: continue
            val type = normalizeType(target.s("target_type").ifEmpty { card.s("target_type") }).ifEmpty { typeFromUri(target.s("uri")) }
            val id = target.s("id")
            val title = oneLine(target.s("title"))
            if (id.isEmpty() || title.isEmpty()) continue
            val itemIsMovie: Boolean? = when (type) { "movie" -> true; "tv", "show" -> false; else -> null }
            if (isMovie != null && itemIsMovie != null && itemIsMovie != isMovie) continue
            val itemYear = yearOf(target.s("year"))
            var score = suggestionScore(normKeyword, normalizeMatchText(title), index)
            val y = itemYear.toIntOrNull()
            if (targetYear != null && y != null) {
                val diff = Math.abs(targetYear - y)
                if (diff == 0) score += 20 else if (diff == 1) score += 8
            }
            score = Math.round(score * 10) / 10.0
            scored += JSONObject()
                .put("id", id)
                .put("type", type.ifEmpty { "tv" })
                .put("title", title)
                .put("year", itemYear)
                .put("poster", pickImage(target.s("cover_url"), target.o("pic").s("large"), target.o("pic").s("normal")))
                .put("cardSubtitle", oneLine(target.s("card_subtitle")))
                .put("rating", rating(target.o("rating")))
                .put("url", target.s("url"))
                .put("score", score)
        }
        val candidates = scored.sortedByDescending { it.optDouble("score") }.take(size)
        val best = candidates.firstOrNull()?.takeIf { it.optDouble("score") >= MATCH_THRESHOLD }
        return@withContext JSONObject()
            .put("ok", true)
            .put("threshold", MATCH_THRESHOLD)
            .put("matched", best)
            .put("candidates", JSONArray(candidates))
            .put("words", strList(payload.a("words"), 10))
        }
    }

    // ==================== 详情 ====================

    private fun normalizeSubject(raw: JSONObject, fallbackId: String, channel: String): JSONObject {
        val type = normalizeType(raw.s("type")).ifEmpty { typeFromUri(raw.s("uri")) }.ifEmpty { "tv" }
        val id = raw.s("id").ifEmpty { fallbackId }
        val pubdate = strList(raw.a("pubdate"))
        val firstPub = pubdate.optString(0, "")
        val vendors = raw.a("vendors")
        val vendorEpisodes = vendors?.optJSONObject(0).s("episodes_info").let(::oneLine)
        val intro = raw.s("intro").ifEmpty { raw.s("summary") }.ifEmpty { raw.s("description") }
        val comments = raw.i("comment_count")
        val reviews = raw.i("review_count")
        return JSONObject()
            .put("ok", true)
            .put("channel", channel)
            .put("id", id)
            .put("type", type)
            .put("title", oneLine(raw.s("title")))
            .put("originalTitle", oneLine(raw.s("original_title")))
            .put("aka", strList(raw.a("aka"), 6))
            .put("year", yearOf(raw.s("year")).ifEmpty { yearOf(firstPub) })
            .put("cardSubtitle", oneLine(raw.s("card_subtitle")))
            .put("poster", pickImage(raw.o("pic").s("large"), raw.o("pic").s("normal"), raw.s("cover_url")))
            .put("cover", raw.s("cover_url"))
            .put("rating", rating(raw.o("rating")))
            .put("nullRatingReason", oneLine(raw.s("null_rating_reason")))
            .put("intro", stripTags(intro))
            .put("genres", strList(raw.a("genres")))
            .put("countries", strList(raw.a("countries")))
            .put("languages", strList(raw.a("languages")))
            .put("durations", strList(raw.a("durations")))
            .put("releaseDate", dateOf(raw.s("release_date").ifEmpty { firstPub }))
            .put("pubdate", pubdate)
            .put("isReleased", raw.s("is_released") != "false")
            .put("episodesCount", raw.i("episodes_count"))
            .put("episodesInfo", oneLine(raw.s("episodes_info")).ifEmpty { vendorEpisodes })
            .put("shortCommentCount", comments)
            .put("shortCommentCountText", formatCount(comments))
            .put("reviewCount", reviews)
            .put("reviewCountText", formatCount(reviews))
            .put("directors", strList(raw.a("directors")))
            .put("actors", strList(raw.a("actors") ?: raw.a("casts"), 12))
            .put("doubanUrl", "https://movie.douban.com/subject/$id/")
    }

    suspend fun subject(id: String, type: String?): JSONObject {
        return withContext(Dispatchers.IO) {
        val subjectId = id.trim()
        if (subjectId.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        val t = normalizeType(type.orEmpty())
        val path = if (t.isNotEmpty()) "/$t/${enc(subjectId)}" else "/subject/${enc(subjectId)}"
        return@withContext cached("subject:$path", 600) {
            val (json, channel) = doubanJson(path, type = t, id = subjectId)
            if (!json.has("id")) throw DoubanHttpException(502, "豆瓣详情为空")
            normalizeSubject(json, subjectId, channel)
        }
        }
    }

    private fun parseDurationSeconds(runtime: String): Int {
        val parts = runtime.trim().split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 0
        }.coerceAtLeast(0)
    }

    /** 拉取豆瓣条目预告片/花絮列表（签名 MP4 时效较短，缓存 180 秒，正式预告片优先） */
    suspend fun trailers(id: String, type: String?): JSONObject {
        return withContext(Dispatchers.IO) {
        val subjectId = id.trim()
        if (subjectId.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        val t = normalizeType(type.orEmpty()).ifEmpty { "tv" }
        val path = "/$t/${enc(subjectId)}/trailers"
        return@withContext cached("trailers:$path", 180) {
            val (json, channel) = doubanJson(path, type = t, id = subjectId)
            val raw = json.a("trailers") ?: JSONArray()
            val list = mutableListOf<Pair<Boolean, JSONObject>>()
            for (i in 0 until raw.length()) {
                val it = raw.optJSONObject(i) ?: continue
                val videoUrl = it.s("video_url")
                if (!videoUrl.startsWith("http://") && !videoUrl.startsWith("https://")) continue
                val tid = it.s("id").ifEmpty { i.toString() }
                val typeCode = it.s("type")
                val typeName = oneLine(it.s("type_name"))
                val title = oneLine(it.s("title")).ifEmpty { typeName.ifEmpty { "豆瓣预告片" } }
                val runtime = it.s("runtime")
                val isOfficialTrailer = typeCode.equals("A", ignoreCase = true) || typeName.contains("预告") || title.contains("预告")
                val obj = JSONObject()
                    .put("id", tid)
                    .put("title", title)
                    .put("type", typeCode)
                    .put("typeName", typeName)
                    .put("coverUrl", it.s("cover_url"))
                    .put("runtime", runtime)
                    .put("durationSeconds", parseDurationSeconds(runtime))
                    .put("videoUrl", videoUrl)
                list += (isOfficialTrailer to obj)
            }
            val ordered = JSONArray()
            list.filter { it.first }.forEach { ordered.put(it.second) }
            list.filterNot { it.first }.forEach { ordered.put(it.second) }
            JSONObject()
                .put("ok", true)
                .put("channel", channel)
                .put("id", subjectId)
                .put("type", t)
                .put("trailers", ordered)
        }
        }
    }

    // ==================== 短评 / 长评 / 回复 ====================

    suspend fun interests(id: String, type: String?, start: Int, count: Int, order: String = "hot"): JSONObject {
        return withContext(Dispatchers.IO) {
        val subjectId = id.trim()
        if (subjectId.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        val t = normalizeType(type.orEmpty()).ifEmpty { "tv" }
        val size = count.coerceIn(1, 50)
        val st = start.coerceAtLeast(0)
        val orderBy = if (order in setOf("hot", "time", "rating")) order else "hot"
        val path = "/$t/${enc(subjectId)}/interests"
        return@withContext cached("interests:$path:$st:$size:$orderBy", 300) {
            val (json, channel) = doubanJson(path, mapOf("start" to st, "count" to size, "order_by" to orderBy), t, subjectId)
            val items = JSONArray()
            val arr = json.a("interests") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val item = JSONObject()
                    .put("id", it.s("id"))
                    .put("comment", oneLine(it.s("comment")))
                    .put("createTime", it.s("create_time"))
                    .put("date", dateOf(it.s("create_time")))
                    .put("rating", rating(it.o("rating")))
                    .put("voteCount", it.i("vote_count"))
                    .put("user", user(it.o("user")))
                    .put("status", it.s("status"))
                    .put("ipLocation", it.s("ip_location"))
                    .put("url", it.s("sharing_url"))
                if (item.s("id").isNotEmpty() || item.s("comment").isNotEmpty()) items.put(item)
            }
            page(JSONObject().put("id", subjectId).put("type", t).put("order", orderBy), st, size, json.i("total"), items, channel)
        }
        }
    }

    private fun normalizeReview(it: JSONObject): JSONObject {
        val photos = JSONArray()
        val arr = it.a("photos") ?: JSONArray()
        for (i in 0 until arr.length()) {
            if (photos.length() >= 9) break
            val img = arr.optJSONObject(i).o("image")
            val url = pickImage(img.o("large").s("url"), img.o("normal").s("url"), img.o("raw").s("url"))
            if (url.isNotEmpty()) photos.put(url)
        }
        val subject = it.o("subject")
        return JSONObject()
            .put("id", it.s("id"))
            .put("title", oneLine(it.s("title")))
            .put("abstract", stripTags(it.s("abstract")))
            .put("createTime", it.s("create_time"))
            .put("date", dateOf(it.s("create_time")))
            .put("rating", rating(it.o("rating")))
            .put("usefulCount", it.i("useful_count"))
            .put("commentsCount", it.i("comments_count"))
            .put("resharesCount", it.i("reshares_count"))
            .put("readCount", it.i("read_count"))
            .put("user", user(it.o("user")))
            .put("photos", photos)
            .put("subject", subject?.let { s -> JSONObject().put("id", s.s("id")).put("title", oneLine(s.s("title"))) })
            .put("url", it.s("url").ifEmpty { it.s("sharing_url") })
    }

    suspend fun reviews(id: String, type: String?, start: Int, count: Int): JSONObject {
        return withContext(Dispatchers.IO) {
        val subjectId = id.trim()
        if (subjectId.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        val t = normalizeType(type.orEmpty()).ifEmpty { "tv" }
        val size = count.coerceIn(1, 50)
        val st = start.coerceAtLeast(0)
        val path = "/$t/${enc(subjectId)}/reviews"
        return@withContext cached("reviews:$path:$st:$size", 300) {
            val (json, channel) = doubanJson(path, mapOf("start" to st, "count" to size), t, subjectId)
            val items = JSONArray()
            val arr = json.a("reviews") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)?.let(::normalizeReview) ?: continue
                if (item.s("id").isNotEmpty()) items.put(item)
            }
            page(JSONObject().put("id", subjectId).put("type", t), st, size, json.i("total"), items, channel)
        }
        }
    }

    suspend fun review(reviewId: String): JSONObject {
        return withContext(Dispatchers.IO) {
        val id = reviewId.trim()
        if (id.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        return@withContext cached("review:$id", 600) {
            val (json, channel) = doubanJson("/review/${enc(id)}")
            val detail = normalizeReview(json)
                .put("ok", true)
                .put("channel", channel)
                .put("content", stripTags(json.s("content")))
                .put("contentHtml", json.s("content"))
                .put("spoiler", json.optBoolean("spoiler", false))
            json.o("subject")?.let { s ->
                detail.put(
                    "subject", JSONObject()
                        .put("id", s.s("id"))
                        .put("title", oneLine(s.s("title")))
                        .put("type", normalizeType(s.s("type")).ifEmpty { typeFromUri(s.s("uri")) })
                        .put("rating", rating(s.o("rating")))
                        .put("poster", pickImage(s.o("pic").s("large"), s.o("pic").s("normal"), s.s("cover_url"))),
                )
            }
            detail
        }
        }
    }

    suspend fun reviewComments(reviewId: String, start: Int, count: Int, order: String = "hot"): JSONObject {
        return withContext(Dispatchers.IO) {
        val id = reviewId.trim()
        if (id.isEmpty()) throw DoubanHttpException(400, "缺少 id")
        val size = count.coerceIn(1, 50)
        val st = start.coerceAtLeast(0)
        val orderBy = if (order == "time") "time" else "hot"
        return@withContext cached("review-comments:$id:$st:$size:$orderBy", 300) {
            val (json, channel) = doubanJson("/review/${enc(id)}/comments", mapOf("start" to st, "count" to size, "order_by" to orderBy))
            val items = JSONArray()
            val arr = json.a("comments") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val item = JSONObject()
                    .put("id", it.s("id"))
                    .put("text", stripTags(it.s("text").ifEmpty { it.s("comment") }))
                    .put("createTime", it.s("create_time"))
                    .put("date", dateOf(it.s("create_time")))
                    .put("voteCount", it.i("vote_count"))
                    .put("isDisabled", it.optBoolean("is_disabled", false))
                    .put("user", user(it.o("author") ?: it.o("user")))
                if (item.s("id").isNotEmpty() || item.s("text").isNotEmpty()) items.put(item)
            }
            val total = json.i("total").takeIf { it > 0 } ?: json.i("num")
            page(JSONObject().put("id", id).put("order", orderBy), st, size, total, items, channel)
        }
        }
    }

    // ==================== 影片信息（IMDb） ====================

    private suspend fun desc(id: String, type: String): JSONObject {
        val t = normalizeType(type).ifEmpty { "movie" }
        val path = "/$t/${enc(id)}/desc"
        return cached("desc:$path", 86400) {
            val (json, _) = doubanJson(path, type = t, id = id)
            val info = LinkedHashMap<String, String>()
            Regex("<td[^>]*>([\\s\\S]*?)</td>\\s*<td[^>]*>([\\s\\S]*?)</td>").findAll(json.s("html")).forEach { m ->
                val k = oneLine(m.groupValues[1])
                val v = oneLine(m.groupValues[2])
                if (k.isNotEmpty() && v.isNotEmpty() && k !in info) info[k] = v
            }
            val imdbRegex = Regex("tt\\d{6,}")
            val imdb = imdbRegex.find(info["IMDb"].orEmpty())?.value
                ?: info.values.firstNotNullOfOrNull { imdbRegex.find(it)?.value }.orEmpty()
            fun split(v: String?) = JSONArray(v.orEmpty().split(Regex("[/／]")).map { oneLine(it) }.filter { it.isNotEmpty() })
            JSONObject()
                .put("imdbId", imdb)
                .put("originalTitle", info["原名"].orEmpty())
                .put("aka", split(info["又名"]))
                .put("genres", split(info["类型"]))
                .put("releaseDate", info["上映日期"].orEmpty())
        }
    }

    // ==================== 热播榜 ====================

    private val HOT_LABELS = mapOf(
        "tv_hot" to "热播剧集", "tv_domestic" to "国产剧", "tv_american" to "欧美剧", "tv_japanese" to "日剧",
        "tv_korean" to "韩剧", "tv_animation" to "动画", "tv_documentary" to "纪录片", "movie_hot" to "热播电影",
        "movie_showing" to "影院热映", "tv_variety_show" to "热播综艺", "show_hot" to "热门综艺",
    )

    private fun normalizeHotItem(item: JSONObject): JSONObject {
        val cover = item.opt("cover")
        val coverUrl = if (cover is String) cover else {
            val c = cover as? JSONObject
            pickImage(c.s("url"), c.s("large"), c.s("normal"))
        }
        return JSONObject()
            .put("id", item.s("id"))
            .put("type", normalizeType(item.s("type")).ifEmpty { typeFromUri(item.s("uri")) })
            .put("title", oneLine(item.s("title")))
            .put("year", yearOf(item.s("year")))
            .put("originalTitle", oneLine(item.s("original_title")))
            .put("poster", pickImage(coverUrl, item.o("pic").s("large"), item.o("pic").s("normal"), item.s("cover_url")))
            .put("rating", rating(item.o("rating")))
            .put("cardSubtitle", oneLine(item.s("card_subtitle")).ifEmpty { oneLine(item.s("info")) })
            .put("episodesInfo", oneLine(item.s("episodes_info")))
            .put("aka", JSONArray())
            .put("url", item.s("url"))
    }

    private data class ImdbPatch(val imdbId: String, val originalTitle: String, val aka: JSONArray?)

    /** 并发 6 补 IMDb / 原名 / 又名，返回全新 JSONArray，绝不原地改共享缓存对象；已补过的条目不再重复查 desc */
    private suspend fun attachImdb(items: JSONArray?): JSONArray? = withContext(Dispatchers.IO) {
        if (items == null) return@withContext null
        val missing = (0 until items.length()).mapNotNull { i -> items.optJSONObject(i)?.let { i to it } }
            .filter { (_, item) -> item.s("type").isNotEmpty() && item.s("id").isNotEmpty() && !item.has("imdbId") }
        if (missing.isEmpty()) return@withContext items
        val semaphore = Semaphore(6)
        val patches: Map<Int, ImdbPatch> = coroutineScope {
            missing.map { (index, item) ->
                async {
                    semaphore.withPermit {
                        try {
                            val d = desc(item.s("id"), item.s("type"))
                            index to ImdbPatch(d.s("imdbId"), d.s("originalTitle"), d.a("aka"))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
            }.awaitAll().mapNotNull { it?.let { (k, v) -> k to v } }.toMap()
        }
        val out = JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i)
            val patch = patches[i]
            if (item != null && patch != null) {
                val copy = shallowCopy(item).put("imdbId", patch.imdbId)
                if (patch.originalTitle.isNotEmpty()) copy.put("originalTitle", patch.originalTitle)
                if ((patch.aka?.length() ?: 0) > 0) copy.put("aka", patch.aka)
                out.put(copy)
            } else {
                out.put(items.opt(i))
            }
        }
        out
    }

    suspend fun hot(collection: String, start: Int, count: Int, withImdb: Boolean): JSONObject {
        return withContext(Dispatchers.IO) {
        val name = collection.trim().ifEmpty { "tv_hot" }
        if (!Regex("^[a-z0-9_]{2,40}$").matches(name)) throw DoubanHttpException(400, "榜单名不合法")
        val size = count.coerceAtLeast(1)
        val st = start.coerceAtLeast(0)
        val cacheKey = "hot:$name:$st:$size"
        val payload = cached(cacheKey, 900) {
            val range = collectionRange("/subject_collection/$name/items", mapOf("playable" to 0), "subject_collection_items", st, size)
            val json = range.json
            val items = JSONArray()
            val arr = range.rows
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)?.let(::normalizeHotItem) ?: continue
                if (item.s("id").isNotEmpty() && item.s("title").isNotEmpty()) items.put(item)
            }
            val label = oneLine(json.o("subject_collection").s("name")).ifEmpty { HOT_LABELS[name] ?: name }
            page(JSONObject().put("collection", name).put("label", label), st, size, range.total, items, range.channel)
                .put("hasMore", range.hasMore)
        }
        if (withImdb) {
            attachImdb(payload.a("items"))?.let { enriched ->
                payload.put("items", enriched)
                storeInCache(cacheKey, payload, 900)
            }
        }
        return@withContext payload
        }
    }

    /** 拉取豆瓣片单（迷雾剧场 / 白夜剧场 / X剧场 / 恋恋剧场 / 芒果季风等），默认把已播有评分的正片排在待播剧前面 */
    suspend fun doulist(
        doulistId: String,
        start: Int = 0,
        count: Int = 24,
        prioritizeRated: Boolean = true,
    ): JSONObject {
        return withContext(Dispatchers.IO) {
        val id = doulistId.trim()
        if (!Regex("^[0-9]{4,16}$").matches(id)) throw DoubanHttpException(400, "片单 ID 不合法")
        val st = start.coerceAtLeast(0)
        val size = count.coerceAtLeast(1)
        // Fill the exact raw range if the upstream caps count; ranking never changes offsets.
        return@withContext cached("doulist:$id:$st:$size:$prioritizeRated", 900) {
            val range = collectionRange("/doulist/$id/items", emptyMap(), "items", st, size)
            val arr = range.rows
            val parsed = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val targetId = it.s("target_id").ifEmpty { it.s("id") }
                val title = oneLine(it.s("title"))
                if (targetId.isEmpty() || title.isEmpty()) continue
                val uri = it.s("uri").ifEmpty { it.s("url") }
                val type = normalizeType(it.s("type")).ifEmpty { typeFromUri(uri) }.ifEmpty { "tv" }
                val sub = oneLine(it.s("subtitle")).ifEmpty { oneLine(it.s("card_subtitle")) }
                val yr = yearOf(it.s("year")).ifEmpty { yearOf(sub) }
                val poster = pickImage(
                    it.s("cover_url"),
                    it.o("pic").s("large"),
                    it.o("pic").s("normal"),
                )
                val obj = JSONObject()
                    .put("id", targetId)
                    .put("type", type)
                    .put("title", title)
                    .put("year", yr)
                    .put("originalTitle", "")
                    .put("poster", poster)
                    .put("rating", rating(it.o("rating")))
                    .put("cardSubtitle", sub)
                    .put("episodesInfo", "")
                    .put("aka", JSONArray())
                    .put("url", uri)
                parsed += obj
            }
            val ordered = if (prioritizeRated && st == 0) {
                val (rated, unrated) = parsed.partition { (it.optJSONObject("rating")?.optDouble("value") ?: 0.0) > 0.0 }
                (rated + unrated)
            } else {
                parsed
            }
            val items = JSONArray()
            ordered.forEach { items.put(it) }
            page(JSONObject().put("doulistId", id), st, size, range.total, items, range.channel)
                .put("hasMore", range.hasMore)
        }
        }
    }

    /** 豆瓣多标签推荐（支持按国内流媒体平台、形式、类型、地区与排序实时拉取剧集/电影/综艺/国漫） */
    suspend fun recommend(
        kind: String,
        tags: String,
        sort: String = "T",
        start: Int = 0,
        count: Int = 24,
    ): JSONObject {
        return withContext(Dispatchers.IO) {
        val ep = if (kind == "movie") "movie" else "tv"
        val cleanTags = tags.trim()
        val cleanSort = if (sort in setOf("T", "U", "S", "R")) sort else "T"
        val st = start.coerceAtLeast(0)
        val size = count.coerceAtLeast(1)
        return@withContext cached("rec:$ep:$cleanTags:$cleanSort:$st:$size", 900) {
            val range = collectionRange(
                "/$ep/recommend",
                mapOf(
                    "refresh" to 0,
                    "selected_categories" to "{}",
                    "uncollect" to "false",
                    "tags" to cleanTags,
                    "sort" to cleanSort,
                ),
                arrayKey = "items", start = st, count = size, type = ep,
            )
            val arr = range.rows
            val items = JSONArray()
            for (i in 0 until arr.length()) {
                val raw = arr.optJSONObject(i) ?: continue
                val rawType = normalizeType(raw.s("type")).ifEmpty { typeFromUri(raw.s("uri")) }
                if (rawType.isEmpty() || (ep == "movie" && rawType != "movie") || (ep == "tv" && rawType !in setOf("tv", "show"))) {
                    continue
                }
                val item = normalizeHotItem(raw)
                if (item.s("id").isNotEmpty() && item.s("title").isNotEmpty()) items.put(item)
            }
            page(JSONObject().put("kind", ep).put("tags", cleanTags).put("sort", cleanSort), st, size, range.total, items, range.channel)
                .put("hasMore", range.hasMore)
        }
        }
    }

    /** 豆瓣待映/待播，复用精确 raw offset 读取，不根据过滤后的条目数移动游标。 */
    suspend fun comingSoon(kind: String, start: Int, count: Int): JSONObject {
        return withContext(Dispatchers.IO) {
        require(kind == "movie" || kind == "tv")
        val st = start.coerceAtLeast(0)
        val size = count.coerceAtLeast(1)
        val payload = cached("coming:$kind:$st:$size", 900) {
            val range = collectionRange(
                "/$kind/coming_soon", mapOf("sortby" to "hot"),
                arrayKey = "subjects", start = st, count = size, type = kind,
            )
            val items = JSONArray()
            val arr = range.rows
            for (i in 0 until arr.length()) {
                val raw = arr.optJSONObject(i) ?: continue
                val item = normalizeHotItem(raw)
                if (item.s("type").isEmpty()) item.put("type", kind)
                if (item.s("year").isEmpty()) item.put("year", yearOf(raw.s("pubdate")))
                if (item.s("id").isNotEmpty() && item.s("title").isNotEmpty()) items.put(item)
            }
            page(JSONObject().put("kind", kind), st, size, range.total, items, range.channel)
                .put("hasMore", range.hasMore)
        }
        attachImdb(payload.a("items"))
        return@withContext payload
        }
    }

    /** 探活：能拿到搜索建议就算通 */
    suspend fun ping(): Boolean = try {
        doubanJson("/search/suggestion", mapOf("q" to "test", "loc_id" to LOC_ID, "start" to 0, "count" to 1))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}
