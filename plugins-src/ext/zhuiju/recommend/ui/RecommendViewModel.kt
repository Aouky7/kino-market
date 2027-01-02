package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.EntryDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfStyle
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.recommendItemKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class RecommendViewModel : ViewModel() {

    var bannerItems by mutableStateOf<List<RecommendItem>>(emptyList())
        private set
    var bannerLoading by mutableStateOf(true)
        private set
    var bannerIndex by mutableIntStateOf(0)
        private set
    var hotError by mutableStateOf("")
        private set

    var mainModules by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var collectorDecks by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var theaterDecks by mutableStateOf<List<ShelfDef>>(emptyList())
        private set
    var companies by mutableStateOf<List<EntryDef>>(emptyList())
        private set
    var studios by mutableStateOf<List<EntryDef>>(emptyList())
        private set

    var sectionItems by mutableStateOf<Map<String, List<RecommendItem>>>(emptyMap())
        private set

    var studioBackdrops by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    val tmdbReady: Boolean get() = RecommendCatalog.tmdbReady

    private var loadJob: Job? = null
    private var studioJob: Job? = null

    fun selectBanner(index: Int) {
        if (bannerItems.isNotEmpty()) bannerIndex = index.coerceIn(0, bannerItems.size - 1)
    }

    fun loadAll(force: Boolean = false) {
        if (!force && (loadJob?.isActive == true || bannerItems.isNotEmpty())) return
        loadJob?.cancel()
        studioJob?.cancel()
        loadJob = viewModelScope.launch {
            bannerLoading = true
            hotError = ""
            val mods = RecommendCatalog.mainModules()
            val decks = RecommendCatalog.collectorDecks
            val theaters = RecommendCatalog.theaterDecks
            val compList = RecommendCatalog.visibleCompanies()
            val studioList = RecommendCatalog.studios
            mainModules = mods
            collectorDecks = decks
            theaterDecks = theaters
            companies = compList
            studios = studioList

            // 主视觉优先挑有宽幅剧照的高热条目，并并发拉满 TMDB 官方透明 Logo + 无字 16:9 剧照
            val heroPage = RecommendCatalog.load(RecommendCatalog.hero, pageSize = 10, withLogo = true, logoLimit = 8)
            val heroPool = heroPage?.items.orEmpty()
            val cleanHero = heroPool.filter { it.hasCleanBackdrop() }
            val heroCandidates = (cleanHero + heroPool.filterNot { it.hasCleanBackdrop() }).distinctBy { it.id }
            val heroCount = heroCandidates.size.coerceAtMost(10).let { it - (it % 2) }
            bannerItems = heroCandidates.take(heroCount)
            bannerIndex = 0
            bannerLoading = false

            preloadEntryBackdrops(compList + studioList)

            val heroKeys = bannerKeysOf(bannerItems)
            var okCount = if (bannerItems.isNotEmpty()) 1 else 0
            okCount += loadBatch(mods, heroKeys)
            okCount += loadBatch(decks, emptySet())
            okCount += loadBatch(theaters, emptySet())

            if (okCount == 0) hotError = "暂时无法连接豆瓣与 TMDB，请检查网络后重试"
        }
    }

    private suspend fun loadBatch(targets: List<ShelfDef>, heroKeys: Set<String>): Int {
        var loaded = 0
        targets.chunked(3).forEach { batch ->
            val pages = coroutineScope {
                batch.map { def ->
                    async {
                        val needLogos = def.style == ShelfStyle.LOGO_BACKDROP
                        val size = if (def.style == ShelfStyle.FAN_DECK) 5 else 14
                        def to RecommendCatalog.load(def, pageSize = size, withLogo = needLogos, logoLimit = 8, preview = true)
                    }
                }.awaitAll()
            }
            val next = sectionItems.toMutableMap()
            pages.forEach { (def, page) ->
                if (page != null) {
                    loaded++
                    next[def.key] = (when (def.style) {
                        ShelfStyle.FAN_DECK -> page.items
                        else -> excludeItems(page.items, heroKeys).ifEmpty { page.items }
                    }).distinctBy { recommendItemKey(it) }
                }
            }
            sectionItems = next
        }
        return loaded
    }

    private fun preloadEntryBackdrops(entries: List<EntryDef>) {
        if (entries.isEmpty()) return
        studioJob = viewModelScope.launch {
            entries.chunked(4).forEach { batch ->
                val results = batch.map { entry ->
                    async {
                        val page = RecommendCatalog.load(entry.shelf, page = 0, pageSize = 3)
                        val art = page?.items?.firstOrNull { it.hasCleanBackdrop() }?.fullBackdropPath
                            ?: page?.items?.firstOrNull()?.let { it.fullBackdropPath.ifEmpty { it.fullPosterPath } }.orEmpty()
                        entry.key to art
                    }
                }.awaitAll()
                val next = studioBackdrops.toMutableMap()
                results.forEach { (k, url) -> if (url.isNotEmpty()) next[k] = url }
                studioBackdrops = next
            }
        }
    }
}

fun bannerKeysOf(banner: List<RecommendItem>): Set<String> =
    banner.flatMap { listOf(it.id, "${it.title}|${it.year.orEmpty()}") }.toSet()

fun excludeItems(items: List<RecommendItem>, keys: Set<String>): List<RecommendItem> =
    items.filter { !keys.contains(it.id) && !keys.contains("${it.title}|${it.year.orEmpty()}") }
