package com.github.tvbox.osc.mobile.ext.zhuiju.data

import android.util.Log
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktApi
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.traktKey
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAvailability
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktMedia
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbMatcher
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbTvDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * 追更的 TMDB 资料：中文剧名、海报、剧照、每季集数与播出日期。
 * Trakt 只管「追了什么、看到哪、什么时候播」，叫什么、长什么样一律走这里（中文、走 TMDB 代理和缓存）。
 *
 * 同时负责 TMDB 排期兜底：Trakt 没连接，或 Trakt 日历这段时间没有这部剧（国产剧常见）时，
 * 用 TMDB 当季的逐集播出日期排进周历（只有日期，没有时刻）。
 */
object ZhuijuMeta {

    private const val TAG = "ZhuijuMeta"
    private const val META_TTL = 12 * 3600_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tvCache = ConcurrentHashMap<Int, TmdbTvDetail>()
    private val seasonCache = ConcurrentHashMap<String, TmdbSeasonDetail>()
    private var refreshJob: Job? = null
    private val platformTried: MutableSet<Int> = java.util.Collections.synchronizedSet(HashSet())

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val available: Boolean get() = TmdbApi.isConfigured

    fun cachedTv(tmdbId: Int): TmdbTvDetail? = tvCache[tmdbId]
    fun cachedSeason(tmdbId: Int, season: Int): TmdbSeasonDetail? = seasonCache["$tmdbId:$season"]

    suspend fun tv(tmdbId: Int): TmdbTvDetail? {
        tvCache[tmdbId]?.let { return it }
        if (!available) return null
        return runCatching { TmdbApi.getTvDetail(tmdbId) }
            .onFailure { if (it is CancellationException) throw it else Log.w(TAG, "剧集资料取不到 $tmdbId: ${it.message}") }
            .getOrNull()?.takeIf { it.id > 0 }?.also { tvCache[tmdbId] = it }
    }

    suspend fun season(tmdbId: Int, season: Int): TmdbSeasonDetail? {
        val key = "$tmdbId:$season"
        seasonCache[key]?.let { return it }
        if (!available) return null
        return runCatching { TmdbApi.getTvSeasonDetail(tmdbId, season) }
            .onFailure { if (it is CancellationException) throw it else Log.w(TAG, "季资料取不到 $key: ${it.message}") }
            .getOrNull()?.also { seasonCache[key] = it }
    }

    suspend fun episode(tmdbId: Int, season: Int, number: Int): TmdbEpisodeDetail? =
        season(tmdbId, season)?.episodes?.firstOrNull { it.episodeNumber == number }

    /** 剧照：集剧照（still）16:9 优先，没有用剧照背景，最后用海报 */
    suspend fun stillUrl(follow: ZhuijuFollow, season: Int, number: Int): String {
        val id = follow.tmdbInt
        val still = id?.let { episode(it, season, number)?.stillPath }
        return when {
            !still.isNullOrEmpty() -> TmdbApi.getImageUrl(still, "w780")
            follow.backdrop.isNotEmpty() -> follow.backdrop
            else -> follow.poster
        }
    }

    fun cachedStill(follow: ZhuijuFollow, season: Int, number: Int): String? {
        val id = follow.tmdbInt ?: return null
        val path = cachedSeason(id, season)?.episodes?.firstOrNull { it.episodeNumber == number }?.stillPath
        return path?.takeIf { it.isNotEmpty() }?.let { TmdbApi.getImageUrl(it, "w780") }
    }

    /**
     * 自动匹配追更的剧，以 Trakt 为准（Trakt 没收录的追不了）：
     * 1. TMDB 匹配器（中文名准，和 TMDB 详情页同一套）依次试 [zhuijuTitleVariants] 的几个名字，找到后确认 Trakt 收录了；
     * 2. 不行就直接搜 Trakt，中文名（或 Trakt 原名）和标题一致、年份对得上才自动认，否则交给用户手动搜。
     * 连不上 Trakt 时按 TMDB 的结果走，不拦用户。
     */
    suspend fun autoMatch(title: String, year: String?, isMovie: Boolean?): Pair<Int, Boolean>? {
        if (title.isBlank()) return null
        val y = year?.trim()?.take(4)?.takeIf { it.length == 4 }
        val variants = zhuijuTitleVariants(title)
        if (available) {
            for ((index, name) in variants.withIndex()) {
                var hit = runCatching { TmdbMatcher.match(name, y, isMovie) }.getOrNull()
                if (hit == null && index == 0 && y != null) hit = runCatching { TmdbMatcher.match(name, null, isMovie) }.getOrNull()
                if (hit == null) continue
                when (TraktSync.availability(hit.id, hit.isMovie)) {
                    TraktAvailability.Available, TraktAvailability.Unknown -> return hit.id to hit.isMovie
                    TraktAvailability.Missing -> break
                }
            }
        }
        val wanted = variants.map { zhuijuNormalizeTitle(it) }.filter { it.isNotEmpty() }.toSet()
        for (name in variants.take(2)) {
            val found = traktSearch(name, isMovie) ?: return null
            val exact = found.filter { c -> zhuijuNormalizeTitle(c.title) in wanted || c.subtitle?.let { zhuijuNormalizeTitle(it) in wanted } == true }
            val pick = exact.firstOrNull { y == null || it.year == y } ?: exact.singleOrNull()
            if (pick != null) return pick.tmdbId to pick.isMovie
        }
        return null
    }

    /**
     * 在 Trakt 上搜（只留带 tmdb id 的），剧名、海报、年份换成 TMDB 中文资料。连不上 Trakt 返回 null。
     */
    suspend fun traktSearch(query: String, isMovieHint: Boolean?): List<ZhuijuCandidate>? {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val media = try {
            TraktApi.search(text, isMovieHint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Trakt 搜索失败 $text: ${e.message}")
            return null
        }
        val list = media.filter { it.ids.tmdb != null }.distinctBy { (if (it.isMovie) "m" else "s") + it.ids.tmdb }.take(10)
        list.forEach { TraktSync.markAvailable(it.ids.tmdb!!, it.isMovie) }
        val gate = Semaphore(4)
        return coroutineScope { list.map { m -> async { gate.withPermit { candidateOf(m) } } }.awaitAll() }
    }

    /** 连不上 Trakt 时的退路：直接搜 TMDB（选了 Trakt 没收录的，追更卡会提示不能追） */
    suspend fun tmdbSearch(query: String, isMovieHint: Boolean?): List<ZhuijuCandidate> {
        if (!available || query.isBlank()) return emptyList()
        val tvs = if (isMovieHint == true) emptyList() else runCatching { TmdbApi.searchTv(query).results }.getOrNull().orEmpty().map { it to false }
        val movies = if (isMovieHint == false) emptyList() else runCatching { TmdbApi.searchMovie(query).results }.getOrNull().orEmpty().map { it to true }
        return (tvs.take(8) + movies.take(4)).filter { it.first.id > 0 }.map { (item, movie) ->
            ZhuijuCandidate(
                tmdbId = item.id,
                isMovie = movie,
                title = item.displayTitle,
                subtitle = item.displayOriginalName?.takeIf { it != item.displayTitle },
                year = item.date?.take(4).orEmpty(),
                poster = TmdbApi.getImageUrl(item.posterPath, "w185"),
            )
        }
    }

    private suspend fun candidateOf(m: TraktMedia): ZhuijuCandidate {
        val tmdb = m.ids.tmdb!!
        var title = m.title
        var poster = ""
        var year = m.year?.toString().orEmpty()
        if (available) {
            runCatching {
                if (m.isMovie) {
                    val d = TmdbApi.getMovieDetail(tmdb)
                    d.title?.takeIf { it.isNotBlank() }?.let { title = it }
                    poster = TmdbApi.getImageUrl(d.posterPath, "w185")
                    d.releaseDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                } else {
                    tv(tmdb)?.let { d ->
                        d.name?.takeIf { it.isNotBlank() }?.let { title = it }
                        poster = TmdbApi.getImageUrl(d.posterPath, "w185")
                        d.firstAirDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
        return ZhuijuCandidate(tmdb, m.isMovie, title, m.title.takeIf { it.isNotBlank() && it != title }, year, poster)
    }

    suspend fun resolveTmdb(title: String, year: String?, isMovie: Boolean?): Int? = autoMatch(title, year, isMovie)?.first

    /** 后台补全所有追更的资料与排期；[force] 忽略 12 小时有效期 */
    fun requestRefresh(force: Boolean = false) {
        if (!available) return
        if (refreshJob?.isActive == true) return
        refreshJob = scope.launch {
            _refreshing.value = true
            try {
                val all = ZhuijuFollowStore.all()
                val targets = all.filter { force || isStale(it) }
                val gate = Semaphore(3)
                coroutineScope {
                    targets.map { follow -> async { gate.withPermit { runCatching { refresh(follow) } } } }.awaitAll()
                }
                // 资料没过期、但还没有播出平台的（这个字段是后加的）：只补平台，每次启动每部剧最多试一次
                val missing = ZhuijuFollowStore.all().filter {
                    !it.isMovie && it.tmdbInt != null && it.platforms.none { p -> ZhuijuPlatforms.isStreaming(p.name) } && platformTried.add(it.tmdbInt!!)
                }
                coroutineScope {
                    missing.map { follow ->
                        async {
                            gate.withPermit {
                                val list = runCatching { ZhuijuPlatforms.get(follow.tmdbInt!!) }.getOrDefault(emptyList())
                                if (list.isNotEmpty()) ZhuijuFollowStore.update(follow.key) { it.copy(platforms = list) }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                _refreshing.value = false
            }
        }
    }

    /** 只补这一部（刚加追更时） */
    fun refreshSoon(key: String) {
        scope.launch { ZhuijuFollowStore.byKey(key)?.let { runCatching { refresh(it) } } }
    }

    private fun isStale(follow: ZhuijuFollow): Boolean {
        val at = follow.metaFetchedAt ?: return true
        if (follow.tmdbId == null) return true
        return System.currentTimeMillis() - at > META_TTL
    }

    suspend fun refresh(original: ZhuijuFollow) {
        var follow = original
        // 1. 身份：没有 tmdb id 的老条目按标题 + 年份找一次，找到就换成 tmdb key
        if (follow.tmdbInt == null) {
            val id = resolveTmdb(follow.title, follow.year, follow.isMovie) ?: run {
                ZhuijuFollowStore.update(follow.key) { it.copy(metaFetchedAt = System.currentTimeMillis()) }
                return
            }
            val newKey = traktKey(id, follow.isMovie)
            ZhuijuFollowStore.rekey(follow.key, newKey, id.toString())
            follow = ZhuijuFollowStore.byKey(newKey) ?: return
        }
        val tmdb = follow.tmdbInt ?: return
        val now = System.currentTimeMillis()
        if (follow.isMovie) {
            val detail = runCatching { TmdbApi.getMovieDetail(tmdb) }.getOrNull() ?: return
            ZhuijuFollowStore.update(follow.key) {
                it.copy(
                    title = detail.title?.takeIf { t -> t.isNotBlank() } ?: it.title,
                    poster = TmdbApi.getImageUrl(detail.posterPath, "w342").ifEmpty { it.poster },
                    backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280").ifEmpty { it.backdrop },
                    year = detail.releaseDate?.take(4)?.takeIf { y -> y.length == 4 } ?: it.year,
                    genres = detail.genres.take(3).joinToString("/") { g -> g.name }.ifEmpty { it.genres },
                    metaFetchedAt = now,
                )
            }
            return
        }

        val detail = tv(tmdb) ?: return
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val regular = detail.seasons.filter { it.seasonNumber > 0 }

        // 2. 每季集数：早于最新已开播季的整季算已播；最新季和未来季拉逐集日期
        val started = regular.filter { s -> s.airDate?.let { parseDate(it) }?.let { !it.isAfter(today) } == true }
        val latestStarted = started.maxByOrNull { it.seasonNumber }?.seasonNumber
        val upcomingSeasons = regular.filter { s -> s.airDate?.let { parseDate(it) }?.isAfter(today) == true }.map { it.seasonNumber }
        val detailed = listOfNotNull(latestStarted) + upcomingSeasons.take(1)
        val episodesBySeason = detailed.associateWith { n -> season(tmdb, n)?.episodes.orEmpty() }

        val counts = regular.map { s ->
            val episodes = episodesBySeason[s.seasonNumber]
            val total = episodes?.size?.takeIf { it > 0 } ?: (s.episodeCount ?: 0)
            val aired = when {
                episodes != null && episodes.isNotEmpty() ->
                    episodes.count { e -> e.airDate?.let { parseDate(it) }?.let { !it.isAfter(today) } == true }
                latestStarted != null && s.seasonNumber < latestStarted -> total
                s.seasonNumber == latestStarted -> total
                else -> 0
            }
            ZhuijuSeasonProgress(number = s.seasonNumber, aired = aired, total = total)
        }

        // 3. TMDB 排期兜底（只有日期）：本月初 / 7 天前 到 62 天后，和 Trakt 日历同一个范围
        val (windowStart, windowEnd) = zhuijuScheduleWindow(today)
        val tmdbAirs = episodesBySeason.flatMap { (seasonNumber, episodes) ->
            episodes.mapNotNull { e ->
                val date = e.airDate?.let { parseDate(it) } ?: return@mapNotNull null
                val number = e.episodeNumber ?: return@mapNotNull null
                if (date.isBefore(windowStart) || date.isAfter(windowEnd)) return@mapNotNull null
                ZhuijuAiring(
                    season = seasonNumber,
                    number = number,
                    airsAt = date.atStartOfDay(zone).toInstant().toEpochMilli(),
                    timeKnown = false,
                    title = zhuijuEpisodeTitle(e.name),
                    source = ZhuijuAiring.SOURCE_TMDB,
                )
            }
        }.sortedBy { it.airsAt }

        val platforms = if (follow.platforms.none { ZhuijuPlatforms.isStreaming(it.name) }) ZhuijuPlatforms.get(tmdb) else null

        ZhuijuFollowStore.update(follow.key) { item ->
            val windowStartMs = windowStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val traktAirs = item.airs.filter { it.source == ZhuijuAiring.SOURCE_TRAKT && it.airsAt >= windowStartMs }
            // 已连接 Trakt 且 Trakt 日历有这部剧：用 Trakt 的（带精确时刻）；否则用 TMDB 的
            val airs = if (TraktAuth.isConnected) mergeZhuijuAirings(traktAirs, tmdbAirs) else tmdbAirs
            item.copy(
                title = detail.name?.takeIf { it.isNotBlank() } ?: item.title,
                poster = TmdbApi.getImageUrl(detail.posterPath, "w342").ifEmpty { item.poster },
                backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280").ifEmpty { item.backdrop },
                year = detail.firstAirDate?.take(4)?.takeIf { it.length == 4 } ?: item.year,
                genres = detail.genres.take(3).joinToString("/") { it.name }.ifEmpty { item.genres },
                platforms = platforms?.takeIf { it.isNotEmpty() } ?: item.platforms,
                progress = item.progress.withSeasonCounts(counts),
                airs = airs,
                scheduleFetchedAt = now,
                metaFetchedAt = now,
            )
        }
    }

    private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
}

/** 追更搜索结果：身份是 tmdb id（Trakt 和 TMDB 都认），[subtitle] 是 Trakt / TMDB 的原名 */
data class ZhuijuCandidate(
    val tmdbId: Int,
    val isMovie: Boolean,
    val title: String,
    val subtitle: String?,
    val year: String,
    val poster: String,
)

/** 正在播放的追更剧，详情页「追更」页签和周历读它显示「正在看」 */
object ZhuijuNowPlaying {

    data class State(
        val followKey: String,
        val vodId: String,
        val sourceKey: String,
        val episodeText: String,
        val season: Int?,
        val episode: Int?,
        val fraction: Float,
        val marked: Boolean,
        val at: Long,
    )

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    fun update(state: State) {
        _state.value = state
    }
}

/**
 * 播出平台：TMDB 剧集的 networks（爱奇艺、腾讯视频、Netflix…），带台标。
 * 界面插件的 TmdbTvDetail 没有这个字段，这里自己请求一次 /tv/{id}，按剧缓存在内存，追更条目上持久化。
 */
object ZhuijuPlatforms {

    private val cache = ConcurrentHashMap<Int, List<ZhuijuPlatform>>()
    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** TMDB 的台名是英文，常见的换成中文 */
    private val NAMES = mapOf(
        "iqiyi" to "爱奇艺", "tencent video" to "腾讯视频", "youku" to "优酷", "mango tv" to "芒果TV",
        "hunan tv" to "湖南卫视", "bilibili" to "哔哩哔哩", "sohu tv" to "搜狐视频", "sohu" to "搜狐视频",
        "migu video" to "咪咕视频", "le.com" to "乐视视频", "pptv" to "PPTV", "xigua video" to "西瓜视频",
        "douyin" to "抖音", "kuaishou" to "快手", "dragon tv" to "东方卫视", "zhejiang tv" to "浙江卫视",
        "jiangsu tv" to "江苏卫视", "beijing tv" to "北京卫视", "cctv-1" to "CCTV-1", "cctv-8" to "CCTV-8",
    )

    /** 流媒体平台（按 TMDB 原名或换过的中文名认） */
    private val STREAMING = setOf(
        "爱奇艺", "腾讯视频", "优酷", "芒果TV", "哔哩哔哩", "搜狐视频", "咪咕视频", "乐视视频", "PPTV", "西瓜视频", "抖音", "快手",
        "netflix", "disney+", "hbo max", "max", "hbo", "apple tv+", "amazon prime video", "prime video", "hulu", "paramount+",
        "peacock", "viu", "wetv", "iqiyi", "youku", "tencent video", "mango tv", "bilibili", "crunchyroll", "u-next", "tving", "coupang play", "wavve",
    )

    fun isStreaming(name: String): Boolean = name in STREAMING || name.lowercase() in STREAMING

    fun cached(tmdbId: Int): List<ZhuijuPlatform>? = cache[tmdbId]

    suspend fun get(tmdbId: Int): List<ZhuijuPlatform> {
        cache[tmdbId]?.let { return it }
        if (!TmdbApi.isConfigured) return emptyList()
        val list = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val request = okhttp3.Request.Builder()
                    .url("${TmdbApi.apiUrl}/tv/$tmdbId?language=zh-CN")
                    .header("Authorization", "Bearer ${TmdbApi.accessToken}")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val json = org.json.JSONObject(response.body()?.string().orEmpty())
                    val arr = json.optJSONArray("networks") ?: return@use emptyList()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val raw = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        ZhuijuPlatform(
                            name = NAMES[raw.lowercase()] ?: raw,
                            logo = o.optString("logo_path").takeIf { it.isNotBlank() && it != "null" }?.let { TmdbApi.getImageUrl(it, "w154") }.orEmpty(),
                        )
                    }.distinctBy { it.name }
                        // 流媒体平台排在电视台前面：两京十五日 TMDB 上是 CCTV-8 + 爱奇艺，用户要找的是爱奇艺
                        .sortedBy { if (isStreaming(it.name)) 0 else 1 }
                        .take(3)
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        } ?: return emptyList()
        cache[tmdbId] = list
        return list
    }
}
