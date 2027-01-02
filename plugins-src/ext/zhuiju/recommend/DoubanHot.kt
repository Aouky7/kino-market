package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import android.util.Log
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture

/** 豆瓣热播榜条目 */
data class DoubanHotItem(
    val id: String = "",
    val type: String = "",
    val title: String = "",
    val year: String = "",
    val poster: String = "",
    val rating: Double = 0.0,
    val cardSubtitle: String = "",
    val episodesInfo: String = "",
    val imdbId: String = "",
    val originalTitle: String = "",
    val aka: List<String> = emptyList(),
    val tmdb: DoubanHotTmdb? = null,
) {
    val isMovie: Boolean get() = type == "movie"

    /** 类型 + 集数，和豆瓣卡片副标题保持一致 */
    val subtitle: String
        get() = listOf(cardSubtitle, episodesInfo).filter { it.isNotEmpty() }.joinToString(" · ")

    companion object {
        fun fromJson(json: JSONObject): DoubanHotItem {
            val tmdbJson = json.optJSONObject("tmdb")
            return DoubanHotItem(
                id = json.optString("id"),
                type = json.optString("type"),
                title = json.optString("title").trim(),
                year = json.optString("year").trim(),
                poster = json.optString("poster"),
                rating = json.optJSONObject("rating")?.optDouble("value") ?: 0.0,
                cardSubtitle = json.optString("cardSubtitle"),
                episodesInfo = json.optString("episodesInfo"),
                imdbId = json.optString("imdbId").trim(),
                originalTitle = json.optString("originalTitle").trim(),
                aka = json.optJSONArray("aka")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty(),
                tmdb = tmdbJson?.let(DoubanHotTmdb::fromJson),
            )
        }
    }
}

/** 服务端映射好的 TMDB 信息（只回路径，客户端用自己的图片代理拼） */
data class DoubanHotTmdb(
    val id: Int = 0,
    val type: String = "tv",
    val title: String = "",
    val year: String = "",
    val posterPath: String = "",
    val backdropPath: String = "",
    val logoPath: String = "",
    val thumbnailPath: String = "",
    val rating: Double = 0.0,
    val overview: String = "",
) {
    val isMovie: Boolean get() = type == "movie"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("title", title)
        .put("year", year)
        .put("posterPath", posterPath)
        .put("backdropPath", backdropPath)
        .put("logoPath", logoPath)
        .put("thumbnailPath", thumbnailPath)
        .put("rating", rating)
        .put("overview", overview)

    companion object {
        fun fromJson(json: JSONObject) = DoubanHotTmdb(
            id = json.optInt("id", 0),
            type = json.optString("type").ifEmpty { "tv" },
            title = json.optString("title"),
            year = json.optString("year"),
            posterPath = json.optString("posterPath"),
            backdropPath = json.optString("backdropPath"),
            logoPath = json.optString("logoPath"),
            thumbnailPath = json.optString("thumbnailPath"),
            rating = json.optDouble("rating", 0.0),
            overview = json.optString("overview"),
        )
    }
}

/** 热播榜分页结果 */
data class DoubanHotPage(
    val collection: String = "",
    val label: String = "",
    val items: List<DoubanHotItem> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
    val start: Int = 0,
) {
    companion object {
        fun fromJson(json: JSONObject) = DoubanHotPage(
            collection = json.optString("collection"),
            label = json.optString("label"),
            items = json.optJSONArray("items")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanHotItem::fromJson) } }
                .orEmpty(),
            total = json.optInt("total", 0),
            hasMore = json.optBoolean("hasMore", false),
            start = json.optInt("start", 0),
        )
    }
}

/** 推荐条目：豆瓣热播榜映射后的统一模型 */
data class RecommendItem(
    val id: String,
    val tmdbId: Int? = null,
    val doubanId: String? = null,
    val type: String = "tv",
    val mediaType: String = "douban",
    val title: String,
    val year: String? = null,
    val posterPath: String,
    val backdropPath: String,
    val rating: Double? = null,
    val doubanRating: Double? = null,
    val genreTitle: String? = null,
    val subTitle: String? = null,
    val episodesInfo: String? = null,
    val description: String? = null,
    val originalName: String? = null,
    val logoPath: String? = null,
    val thumbnailPath: String? = null,
) {
    val isMovie: Boolean get() = type == "movie"

    /** TMDB 路径拼全尺寸图；豆瓣直链原样返回 */
    val fullPosterPath: String
        get() = if (posterPath.startsWith("http")) posterPath else TmdbApi.getImageUrl(posterPath, "w780")

    val fullBackdropPath: String
        get() = if (backdropPath.startsWith("http")) backdropPath else TmdbApi.getImageUrl(backdropPath, "w1280")

    val fullLogoPath: String
        get() = TmdbApi.getImageUrl(TmdbStore.lockedLogo(tmdbId, isMovie) ?: logoPath, "w500")
}

/** 豆瓣热播榜分区定义 */
data class DoubanHotSectionDef(
    val collection: String,
    val title: String,
    val subTitle: String,
    val color: Long,
)

/** 豆瓣热播榜，本地直连豆瓣（DoubanLocal.hot），TMDB 映射交给 DoubanHotMapper */
object DoubanHotApi {

    private const val TAG = "DoubanHot"

    const val tvHot = "tv_hot"
    const val domestic = "tv_domestic"
    const val american = "tv_american"
    const val japanese = "tv_japanese"
    const val korean = "tv_korean"
    const val animation = "tv_animation"
    const val documentary = "tv_documentary"
    const val movieHot = "movie_hot"

    /** 首页分区（轮播取热播剧集前六，其余分区各自一榜） */
    val sectionDefs = listOf(
        DoubanHotSectionDef(domestic, "国产剧", "豆瓣近期热门国产剧", 0xFF2979FF),
        DoubanHotSectionDef(american, "欧美剧", "豆瓣近期热门美剧", 0xFF7C4DFF),
        DoubanHotSectionDef(japanese, "日剧", "豆瓣近期热门日剧", 0xFFFF7043),
        DoubanHotSectionDef(korean, "韩剧", "豆瓣近期热门韩剧", 0xFFEC407A),
        DoubanHotSectionDef(animation, "动画", "豆瓣近期热门动画", 0xFF26C6DA),
        DoubanHotSectionDef(documentary, "纪录片", "豆瓣近期热门纪录片", 0xFF66BB6A),
        DoubanHotSectionDef(movieHot, "热播电影", "豆瓣新片榜", 0xFFFFD700),
    )

    /** 取热播榜并补 IMDb；logoCount 保留参数兼容，logo 由 DoubanHotMapper(withLogo) 取 */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetch(
        collection: String,
        start: Int = 0,
        count: Int = 18,
        logoCount: Int = 0,
    ): DoubanHotPage? {
        if (collection.isEmpty()) return null
        return try {
            val data = com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal.hot(collection, start, count, withImdb = true)
            if (data.optBoolean("ok", false)) DoubanHotPage.fromJson(data) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$collection 请求失败: ${e.message}")
            null
        }
    }

    /** 拉取豆瓣片单（剧场/专题合集） */
    suspend fun fetchDoulist(
        doulistId: String,
        start: Int = 0,
        count: Int = 24,
        prioritizeRated: Boolean = true,
    ): DoubanHotPage? {
        if (doulistId.isBlank()) return null
        return try {
            val data = com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal.doulist(
                doulistId = doulistId,
                start = start,
                count = count,
                prioritizeRated = prioritizeRated,
            )
            if (data.optBoolean("ok", false)) DoubanHotPage.fromJson(data) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "doulist $doulistId 请求失败: ${e.message}")
            null
        }
    }

    /** 按豆瓣标签+排序拉取剧集/电影/综艺/国漫（国内流媒体平台及类型精选主源） */
    suspend fun fetchRecommend(
        kind: String,
        tags: String,
        sort: String = "T",
        start: Int = 0,
        count: Int = 24,
    ): DoubanHotPage? {
        return try {
            val data = com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal.recommend(
                kind = kind,
                tags = tags,
                sort = sort,
                start = start,
                count = count,
            )
            if (data.optBoolean("ok", false)) DoubanHotPage.fromJson(data) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "recommend($kind,$tags,$sort) 请求失败: ${e.message}")
            null
        }
    }

    /** 豆瓣电影待映 / 剧集待播，不保证仅国产。失败返回 null，不能视作耗尽。 */
    suspend fun fetchComingSoon(kind: String, start: Int = 0, count: Int = 18): DoubanHotPage? = try {
        val data = com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanLocal.comingSoon(kind, start, count)
        if (data.optBoolean("ok", false)) DoubanHotPage.fromJson(data) else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "comingSoon($kind) 请求失败: ${e.message}")
        null
    }
}

/** 豆瓣热播条目 → 推荐项：服务端映射优先，客户端 IMDb/标题搜索兜底 */
object DoubanHotMapper {

    private const val TAG = "DoubanHot"

    /** [withLogo] 只在轮播用，每张 logo 都要单独请求 TMDB images */
    suspend fun map(item: DoubanHotItem, withLogo: Boolean = false): RecommendItem {
        val server = item.tmdb ?: DoubanHotMapCache.get(item.id)
        if (server != null && server.id > 0) {
            return fromTmdb(item, ensureLogo(item, server, withLogo))
        }

        val fallback = fromDouban(item)
        if (item.title.isEmpty() || !TmdbApi.isConfigured) return fallback

        val hit = matchTmdb(item) ?: return fallback
        val mapped = DoubanHotTmdb(
            id = hit.id,
            type = if (item.isMovie) "movie" else "tv",
            title = hit.displayTitle,
            year = hit.date?.takeIf { it.length >= 4 }?.substring(0, 4) ?: item.year,
            posterPath = hit.posterPath.orEmpty(),
            backdropPath = hit.backdropPath.orEmpty(),
            rating = hit.voteAverage ?: 0.0,
            overview = hit.overview.orEmpty(),
        )
        val withImages = ensureLogo(item, mapped, withLogo)
        DoubanHotMapCache.put(item.id, withImages)
        return fromTmdb(item, withImages)
    }

    /** 整榜并发映射（6 并发），单条失败降级成豆瓣图，不拖垮整榜 */
    suspend fun mapAll(items: List<DoubanHotItem>, withLogo: Boolean = false, concurrency: Int = 6): List<RecommendItem> =
        kotlinx.coroutines.coroutineScope {
            val result = arrayOfNulls<RecommendItem>(items.size)
            val cursor = java.util.concurrent.atomic.AtomicInteger(0)
            repeat(minOf(items.size, concurrency)) {
                launch(Dispatchers.IO) {
                    while (true) {
                        val index = cursor.getAndIncrement()
                        if (index >= items.size) break
                        result[index] = try {
                            map(items[index], withLogo)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            fromDouban(items[index])
                        }
                    }
                }
            }
            // coroutineScope 等全部 worker 结束后才返回
            result.mapIndexed { i, r -> r ?: fromDouban(items[i]) }
        }

    /** 需要 logo 时补一次 images 请求（服务端没配 token 或没取到 logo 的情况） */
    private suspend fun ensureLogo(item: DoubanHotItem, tmdb: DoubanHotTmdb, withLogo: Boolean): DoubanHotTmdb {
        if (!withLogo || tmdb.logoPath.isNotEmpty()) return tmdb
        val images = imagesOf(
            tmdb.id,
            isMovie = item.isMovie || tmdb.isMovie,
            mainPaths = listOf(tmdb.backdropPath, tmdb.posterPath, item.poster),
        ) ?: return tmdb
        return tmdb.copy(logoPath = images.first, thumbnailPath = tmdb.thumbnailPath.ifEmpty { images.second })
    }

    private suspend fun matchTmdb(item: DoubanHotItem): TmdbItem? {
        if (item.imdbId.isNotEmpty()) {
            try {
                TmdbApi.findByImdb(item.imdbId, item.isMovie)?.let { return it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "IMDb 反查失败 ${item.imdbId}: ${e.message}")
            }
        }
        // 中文名搜不到时，用原名/又名里的英文名再试（综艺基本只有这条路）
        for (keyword in searchKeywords(item)) {
            val hit = searchByTitle(keyword, item)
            if (hit != null) return hit
        }
        return null
    }

    /** 搜索关键词：中文名 → 去季数后缀名 → 原名 → 又名（最多四个，大幅提高国产剧/综艺 TMDB 命中率） */
    private fun searchKeywords(item: DoubanHotItem): List<String> {
        fun clean(value: String) = value
            .replace(Regex("""[（(][^）)]*[）)]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        fun stripSeason(value: String) = value
            .replace(Regex("""\s*第[一二三四五六七八九十百\d]+[季部期].*$"""), "")
            .replace(Regex("""\s*\d+$"""), "")
            .trim()

        val keywords = mutableListOf<String>()
        fun add(value: String) {
            val text = clean(value)
            if (text.isEmpty() || text.length > 60) return
            if (keywords.any { it.lowercase() == text.lowercase() }) return
            keywords.add(text)
        }
        add(item.title)
        add(stripSeason(clean(item.title)))
        add(item.originalTitle)
        for (name in item.aka) {
            if (keywords.size >= 4) break
            add(name)
        }
        return keywords
    }

    private suspend fun searchByTitle(keyword: String, item: DoubanHotItem): TmdbItem? = try {
        val response = if (item.isMovie) TmdbApi.searchMovie(keyword) else TmdbApi.searchTv(keyword)
        if (response.results.isEmpty()) null else pickBest(response.results, item)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** 年份差越小越优先，且必须通过严格片名相似度门槛，杜绝把综艺/新剧误匹配成完全无关的番剧 */
    private fun pickBest(results: List<TmdbItem>, item: DoubanHotItem): TmdbItem? {
        val targetYear = item.year.toIntOrNull()
        val queryNorms = buildList {
            fun norm(s: String) = s.lowercase()
                .replace(Regex("[（(][^）)]*[）)]"), "")
                .replace(Regex("第[一二三四五六七八九十百\\d]+[季部期].*$"), "")
                .replace(Regex("[\\s\\p{P}\\p{S}·，。！？：；、‘’“”《》【】（）()\\[\\]<>_-]+"), "")
                .trim()
            val t = norm(item.title)
            if (t.isNotEmpty()) add(t)
            val tNoDigit = t.replace(Regex("\\d+$"), "")
            if (tNoDigit.length >= 2 && tNoDigit != t) add(tNoDigit)
            val o = norm(item.originalTitle)
            if (o.isNotEmpty()) add(o)
            item.aka.forEach { a -> val n = norm(a); if (n.isNotEmpty()) add(n) }
        }.distinct()
        if (queryNorms.isEmpty()) return null

        fun normCandidate(s: String?) = s.orEmpty().lowercase()
            .replace(Regex("[（(][^）)]*[）)]"), "")
            .replace(Regex("第[一二三四五六七八九十百\\d]+[季部期].*$"), "")
            .replace(Regex("[\\s\\p{P}\\p{S}·，。！？：；、‘’“”《》【】（）()\\[\\]<>_-]+"), "")
            .trim()

        var best: TmdbItem? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (result in results) {
            val candNorms = listOf(
                normCandidate(result.displayTitle),
                normCandidate(result.displayOriginalName),
            ).filter { it.isNotEmpty() }.distinct()

            var titleScore = -1.0
            var exactTitle = false
            for (q in queryNorms) {
                for (c in candNorms) {
                    when {
                        q == c -> { titleScore = maxOf(titleScore, 100.0); exactTitle = true }
                        q.length >= 2 && c.length >= 2 && (c.startsWith(q) || q.startsWith(c)) -> {
                            val ratio = minOf(q.length, c.length).toDouble() / maxOf(q.length, c.length)
                            if (ratio >= 0.65) titleScore = maxOf(titleScore, 70.0 * ratio)
                        }
                        q.length >= 3 && c.length >= 3 && (c.contains(q) || q.contains(c)) -> {
                            val ratio = minOf(q.length, c.length).toDouble() / maxOf(q.length, c.length)
                            if (ratio >= 0.65) titleScore = maxOf(titleScore, 55.0 * ratio)
                        }
                    }
                }
            }
            // 严格门槛：片名不匹配直接拒绝，宁可走豆瓣原生详情也不乱张冠李戴
            if (titleScore < 40.0) continue

            val date = result.date.orEmpty()
            val hitYear = if (date.length >= 4) date.substring(0, 4).toIntOrNull() else null
            var score = titleScore + (result.voteAverage ?: 0.0) / 10.0
            if (targetYear != null && hitYear != null) {
                val diff = Math.abs(targetYear - hitYear)
                if (!exactTitle && diff > 2) continue
                score += when {
                    diff == 0 -> 12.0
                    diff == 1 -> 5.0
                    else -> -diff.toDouble() * 3.0
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = result
            }
        }
        return best
    }

    /** 返回 (logoPath, cleanPortraitOrBackdropPath)：中文 logo 优先；优先挑无字剧照/无字竖海报 */
    private suspend fun imagesOf(tmdbId: Int, isMovie: Boolean, mainPaths: List<String>): Pair<String, String>? = try {
        val images = if (isMovie) TmdbApi.getMovieImages(tmdbId, allLanguages = true) else TmdbApi.getTvImages(tmdbId, allLanguages = true)
        val logo = images.logos
            .sortedByDescending { image ->
                val language = image.iso639_1?.lowercase().orEmpty()
                (image.voteAverage ?: 0.0) + when {
                    language == "zh" || language == "zh-cn" -> 120.0
                    language.startsWith("zh") -> 100.0
                    language == "en" -> 50.0
                    language.isEmpty() -> 15.0
                    else -> 0.0
                }
            }
            .firstOrNull()
        val textlessPoster = images.posters
            .filter { it.iso639_1.isNullOrBlank() && !it.filePath.isNullOrBlank() }
            .maxByOrNull { it.voteAverage ?: 0.0 }
            ?.filePath
        val textlessBackdrop = images.backdrops
            .filter { it.iso639_1.isNullOrBlank() && !it.filePath.isNullOrBlank() }
            .maxByOrNull { it.voteAverage ?: 0.0 }
            ?.filePath
        val candidates = listOfNotNull(textlessPoster, textlessBackdrop) +
            (images.backdrops.mapNotNull { it.filePath } + images.posters.mapNotNull { it.filePath })
                .filter { it.isNotEmpty() }
        val distinct = candidates.firstOrNull { it !in mainPaths } ?: candidates.firstOrNull().orEmpty()
        Pair(logo?.filePath.orEmpty(), distinct)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "images 获取失败 $tmdbId: ${e.message}")
        null
    }

    /** 匹配到 TMDB 时保留豆瓣原本海报（不篡改首页卡片海报），仅补充 TMDB ID、横图、字标与简介 */
    private fun fromTmdb(item: DoubanHotItem, tmdb: DoubanHotTmdb): RecommendItem = RecommendItem(
        id = "tmdb_${tmdb.id}",
        tmdbId = tmdb.id,
        doubanId = item.id,
        type = if (item.isMovie) "movie" else "tv",
        mediaType = "tmdb",
        title = item.title.ifEmpty { tmdb.title },
        year = item.year.ifEmpty { tmdb.year },
        posterPath = item.poster.ifEmpty { tmdb.posterPath },
        backdropPath = tmdb.backdropPath.ifEmpty { item.poster },
        rating = when {
            item.rating > 0 -> item.rating
            tmdb.rating > 0 -> tmdb.rating
            else -> null
        },
        doubanRating = item.rating.takeIf { it > 0 },
        genreTitle = item.subtitle.ifEmpty { tmdb.year },
        subTitle = item.cardSubtitle,
        episodesInfo = item.episodesInfo.ifEmpty { null },
        description = tmdb.overview,
        originalName = item.originalTitle.ifEmpty { null },
        logoPath = tmdb.logoPath.ifEmpty { null },
        thumbnailPath = tmdb.thumbnailPath.ifEmpty { null },
    )

    /** 没匹配到 TMDB 也要能显示：用豆瓣的海报和评分，并保留豆瓣 ID 供统一详情页使用 */
    private fun fromDouban(item: DoubanHotItem): RecommendItem = RecommendItem(
        id = "douban_${item.id}",
        doubanId = item.id,
        type = if (item.isMovie) "movie" else "tv",
        mediaType = "douban",
        title = item.title,
        year = item.year,
        posterPath = item.poster,
        backdropPath = item.poster,
        rating = item.rating.takeIf { it > 0 },
        doubanRating = item.rating.takeIf { it > 0 },
        genreTitle = item.subtitle.ifEmpty { item.year },
        subTitle = item.cardSubtitle,
        episodesInfo = item.episodesInfo.ifEmpty { null },
        originalName = item.originalTitle.ifEmpty { null },
    )
}

/** 客户端映射结果缓存，键是豆瓣 id；进程内常驻内存 LRU（上限 500 条）+ 防抖合并落盘 */
object DoubanHotMapCache {

    private const val STORAGE_KEY = "douban_hot_tmdb_map_v2"
    private const val MAX_ENTRIES = 500
    private const val FLUSH_DELAY_MS = 1500L

    private val lock = Any()
    private val memory = LinkedHashMap<String, DoubanHotTmdb>(64, 0.75f, true)
    private var loaded = false
    private var dirty = false

    private val flushExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "DoubanHotMapCache-Flush").apply { isDaemon = true }
    }
    private var pendingFlush: ScheduledFuture<*>? = null

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        try {
            val raw = Hawk.get(STORAGE_KEY, "{}")
            if (raw.isBlank()) return
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = obj.optJSONObject(key) ?: continue
                runCatching { DoubanHotTmdb.fromJson(item) }.getOrNull()?.let { memory[key] = it }
            }
            trimLocked()
        } catch (e: Exception) {
            // 本地缓存读取异常按空缓存继续
        }
    }

    /** 仅保留最近访问的 MAX_ENTRIES 项；调用方须持有 lock */
    private fun trimLocked() {
        if (memory.size <= MAX_ENTRIES) return
        val iter = memory.entries.iterator()
        val removeCount = memory.size - MAX_ENTRIES
        repeat(removeCount) {
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }

    fun get(doubanId: String): DoubanHotTmdb? {
        if (doubanId.isEmpty()) return null
        synchronized(lock) {
            ensureLoadedLocked()
            return memory[doubanId]
        }
    }

    fun put(doubanId: String, tmdb: DoubanHotTmdb) {
        if (doubanId.isEmpty()) return
        putAll(mapOf(doubanId to tmdb))
    }

    fun putAll(entries: Map<String, DoubanHotTmdb>) {
        if (entries.isEmpty()) return
        synchronized(lock) {
            ensureLoadedLocked()
            entries.forEach { (k, v) -> if (k.isNotEmpty()) memory[k] = v }
            trimLocked()
            dirty = true
            pendingFlush?.cancel(false)
            pendingFlush = flushExecutor.schedule({ flushToDisk() }, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** 单线程执行器串行执行防抖任务：取快照后序列化与 Hawk 写盘均不在锁内阻塞 get/put */
    private fun flushToDisk() {
        val snapshot: Map<String, DoubanHotTmdb>
        synchronized(lock) {
            if (!dirty) return
            dirty = false
            snapshot = LinkedHashMap(memory)
        }
        try {
            val obj = JSONObject()
            snapshot.forEach { (key, value) -> obj.put(key, value.toJson()) }
            Hawk.put(STORAGE_KEY, obj.toString())
        } catch (e: Exception) {
            synchronized(lock) { dirty = true }
        }
    }
}
