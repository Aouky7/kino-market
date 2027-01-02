package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.EntryDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfStyle
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.recommendItemKey
import com.github.tvbox.osc.mobile.tmdb.DoubanDetailFallbackStore
import com.github.tvbox.osc.mobile.tmdb.DoubanFallbackSeed
import com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop
import com.github.tvbox.osc.mobile.ui.adaptive.LocalSetAppNavigationHidden
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig

/**
 * 追剧推荐页 · 原生浅/深双主题自适应 Emby 影院画廊：
 * - 自动跟随 Koreplay 浅色/深色主题（浅色瓷白通透画廊 / 深色影院黑曜石），与浅色液态玻璃底栏 100% 浑然一体
 * - 充分利用 TMDB 官方透明 PNG Logo、无字 16:9 剧照与纯净 2:3 海报，零角标贴纸、零筛选栏
 * - 点击条目保持原 onOpenTmdbDetail / onOpenSearch 链路，不改绑定站源与搜索播放逻辑
 */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendScreen(
    onOpenTmdbDetail: (Int, Boolean) -> Unit,
    onOpenSearch: (String) -> Unit,
    bottomInset: PaddingValues = PaddingValues(0.dp),
) {
    val vm: RecommendViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    LaunchedEffect(Unit) { vm.loadAll() }

    var activeShelf by remember { mutableStateOf<Pair<ShelfDef, String?>?>(null) }
    val setAppNavigationHidden = LocalSetAppNavigationHidden.current
    LaunchedEffect(activeShelf != null, setAppNavigationHidden) {
        setAppNavigationHidden(activeShelf != null)
    }

    val openItem: (RecommendItem) -> Unit = { item ->
        val id = item.tmdbId
        if (id != null && id > 0) {
            onOpenTmdbDetail(id, item.isMovie)
        } else {
            // 未匹配到 TMDB 时，不另起新页面，直接以豆瓣本地资料填充并打开 Koreplay 原生 TMDB 详情页
            val meta = parseItemMeta(item)
            val doubanId = item.doubanId?.takeIf { it.isNotBlank() } ?: item.id.removePrefix("douban_")
            val syntheticId = DoubanDetailFallbackStore.register(
                DoubanFallbackSeed(
                    doubanId = doubanId,
                    type = item.type,
                    title = item.title,
                    year = meta.year,
                    poster = item.fullPosterPath.ifEmpty { item.fullBackdropPath },
                    rating = item.doubanRating ?: item.rating,
                    intro = item.description.orEmpty(),
                    genres = meta.genres,
                    episodesInfo = meta.episodes,
                ),
            )
            onOpenTmdbDetail(syntheticId, item.isMovie)
        }
    }

    PrismThemeScope {
        val c = Prism.colors
        val layout = windowLayout()
        val landscape = layout.landscape
        val horizontalPad = if (landscape) 28.dp else 18.dp
        val listState = rememberLazyListState()
        if (activeShelf == null) {
            NavigationScrollToTop(listState)
        }

        // 保留最近一次打开的二级页引用，退出淡出动画期间不闪白
        var lastShelf by remember { mutableStateOf<Pair<ShelfDef, String?>?>(null) }
        if (activeShelf != null) lastShelf = activeShelf

        SystemBarIconClaim(lightIcons = c.isDark)
        val motionFactor = LocalThemeConfig.current.motion.factor

        val activeHero = vm.bannerItems.getOrNull(vm.bannerIndex)
        val atmosphere = rememberPrismAtmosphere(activeHero?.heroArtUrl())
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        val homeAlpha = animateFloatAsState(
            targetValue = if (c.wallpaper && activeShelf != null) 0f else 1f,
            animationSpec = tween(((if (activeShelf != null) 180f else 160f) * motionFactor).toInt()),
            label = "recommendHomeAlpha",
        )
        Box(Modifier.fillMaxSize().background(c.canvas)) {
            // 一级页常驻内存：从任意二级页返回时 100% 保留纵向滚动、各横向行滚动与轮播进度（零跳回顶部）
            PullToRefreshBox(
                isRefreshing = vm.bannerLoading && vm.bannerItems.isNotEmpty(),
                onRefresh = { vm.loadAll(force = true) },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = homeAlpha.value },
            ) {
                Box(Modifier.fillMaxSize()) {
                    EmbyAmbientBackdrop(atmosphere)

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .tabContentPadding(),
                        contentPadding = PaddingValues(
                            top = statusTop + (if (landscape) 10.dp else 12.dp),
                            bottom = bottomNavClearance(106.dp + bottomInset.calculateBottomPadding()),
                        ),
                    ) {
                        item(key = "emby_hero") {
                            if (landscape) {
                                EmbyLandscapeHero(
                                    items = vm.bannerItems,
                                    loading = vm.bannerLoading,
                                    index = vm.bannerIndex,
                                    atmosphere = atmosphere,
                                    horizontalPad = horizontalPad,
                                    onSelect = vm::selectBanner,
                                    onOpen = openItem,
                                )
                            } else {
                                EmbyPortraitHero(
                                    items = vm.bannerItems,
                                    loading = vm.bannerLoading,
                                    index = vm.bannerIndex,
                                    atmosphere = atmosphere,
                                    horizontalPad = horizontalPad,
                                    onSelect = vm::selectBanner,
                                    onOpen = openItem,
                                )
                            }
                        }

                        if (vm.hotError.isNotEmpty() && vm.bannerItems.isEmpty()) {
                            item(key = "error") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = horizontalPad, vertical = 48.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(c.surface)
                                        .border(0.6.dp, c.hairline, RoundedCornerShape(16.dp))
                                        .clickable { vm.loadAll(force = true) }
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(vm.hotError, color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Spacer(Modifier.height(6.dp))
                                        Text("轻触重试", color = c.gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        vm.mainModules.forEachIndexed { idx, def ->
                            item(key = "mod_${def.key}") {
                                EmbyShelfSection(
                                    def = def,
                                    items = vm.sectionItems[def.key],
                                    landscape = landscape,
                                    horizontalPad = horizontalPad,
                                    onMore = { activeShelf = def to null },
                                    onOpen = openItem,
                                )
                            }

                            if (idx == 1 && vm.companies.isNotEmpty()) {
                                item(key = "company_universe") {
                                    CompanyUniverseSection(
                                        companies = vm.companies,
                                        backdrops = vm.studioBackdrops,
                                        horizontalPad = horizontalPad,
                                        onOpenCompany = { entry -> activeShelf = entry.shelf to vm.studioBackdrops[entry.key] },
                                    )
                                }
                            }

                            if (idx == 2 && vm.theaterDecks.isNotEmpty()) {
                                item(key = "theater_decks") {
                                    TheaterDeckSection(
                                        decks = vm.theaterDecks,
                                        sectionItems = vm.sectionItems,
                                        horizontalPad = horizontalPad,
                                        onOpenDeck = { deck -> activeShelf = deck to null },
                                    )
                                }
                            }

                            if (idx == 3 && vm.studios.isNotEmpty()) {
                                item(key = "prism_studios") {
                                    PrismStudiosSection(
                                        studios = vm.studios,
                                        backdrops = vm.studioBackdrops,
                                        horizontalPad = horizontalPad,
                                        onOpenStudio = { entry -> activeShelf = entry.shelf to vm.studioBackdrops[entry.key] },
                                    )
                                }
                            }

                            if (idx == 4 && vm.collectorDecks.isNotEmpty()) {
                                item(key = "fan_decks") {
                                    CollectorDeckSection(
                                        decks = vm.collectorDecks,
                                        sectionItems = vm.sectionItems,
                                        horizontalPad = horizontalPad,
                                        onOpenDeck = { deck -> activeShelf = deck to null },
                                    )
                                }
                            }
                        }

                        if (vm.mainModules.size <= 4 && vm.collectorDecks.isNotEmpty()) {
                            item(key = "fan_decks_fallback") {
                                CollectorDeckSection(
                                    decks = vm.collectorDecks,
                                    sectionItems = vm.sectionItems,
                                    horizontalPad = horizontalPad,
                                    onOpenDeck = { deck -> activeShelf = deck to null },
                                )
                            }
                        }

                        if (!vm.tmdbReady) {
                            item(key = "tmdb_hint") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = horizontalPad, vertical = 20.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(c.surface)
                                        .border(0.6.dp, c.hairline, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text = "在「设置 → TMDB 配置」填入 Key 后，将自动解锁官方透明 Logo、无字高清剧照、完整海外流媒体与影业全集。",
                                        color = c.textSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 二级页作为独立覆盖层渲染，返回时零重建一级页，丝滑淡出回到原滚动位置
            BackHandler(enabled = activeShelf != null) { activeShelf = null }
            AnimatedVisibility(
                visible = activeShelf != null,
                enter = if (motionFactor > 0f) fadeIn(tween((180f * motionFactor).toInt().coerceAtLeast(1))) else EnterTransition.None,
                exit = if (motionFactor > 0f) fadeOut(tween((160f * motionFactor).toInt().coerceAtLeast(1))) else ExitTransition.None,
            ) {
                lastShelf?.let { (shelf, backdrop) ->
                    RecommendShelfScreen(
                        shelf = shelf,
                        studioBackdrop = backdrop,
                        bottomInset = bottomInset,
                        onBack = { activeShelf = null },
                        onOpen = openItem,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmbyShelfSection(
    def: ShelfDef,
    items: List<RecommendItem>?,
    landscape: Boolean,
    horizontalPad: Dp,
    onMore: () -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    if (items != null && items.isEmpty()) return
    val rowState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(rowState)
    val layout = windowLayout()
    val tabletLandscape = landscape && layout.wide
    val available = layout.widthDp.dp - horizontalPad * 2
    val posterWidth = when {
        tabletLandscape -> 172.dp
        landscape -> 144.dp
        else -> ((available - 24.dp) / 2.48f).coerceIn(104.dp, 154.dp)
    }
    val stillWidth = if (tabletLandscape) 300.dp else if (landscape) 268.dp else (available * 0.72f).coerceAtMost(300.dp)
    val backdropWidth = if (landscape) 304.dp else (available * 0.82f).coerceAtMost(356.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (landscape) 24.dp else 20.dp),
    ) {
        EmbySectionHeader(
            title = def.title,
            horizontalPad = horizontalPad,
            onMore = onMore,
        )
        Spacer(Modifier.height(12.dp))

        if (items == null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPad),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (def.style) {
                    ShelfStyle.LOGO_BACKDROP -> items(2) { PrismShimmer(Modifier.width(backdropWidth).aspectRatio(16f / 9f), RoundedCornerShape(16.dp)) }
                    ShelfStyle.STORY_STILL -> items(2) { PrismShimmer(Modifier.width(stillWidth).aspectRatio(16f / 9f), RoundedCornerShape(14.dp)) }
                    else -> items(4) { PrismShimmer(Modifier.width(posterWidth).aspectRatio(2f / 3f), RoundedCornerShape(13.dp)) }
                }
            }
            return
        }

        when (def.style) {
            ShelfStyle.LOGO_BACKDROP -> {
                val cardW = backdropWidth
                LazyRow(
                    state = rowState,
                    flingBehavior = snap,
                    contentPadding = PaddingValues(horizontal = horizontalPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> "${def.key}_${recommendItemKey(it)}" }) { _, item ->
                        EmbyLogoBackdropCard(item = item, width = cardW, onClick = { onOpen(item) })
                    }
                }
            }
            ShelfStyle.PURE_POSTER -> {
                val cardW = posterWidth
                LazyRow(
                    state = rowState,
                    contentPadding = PaddingValues(horizontal = horizontalPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> "${def.key}_${recommendItemKey(it)}" }) { _, item ->
                        EmbyPurePosterCard(item = item, width = cardW, onClick = { onOpen(item) })
                    }
                }
            }
            ShelfStyle.STORY_STILL -> {
                val cardW = stillWidth
                LazyRow(
                    state = rowState,
                    flingBehavior = snap,
                    contentPadding = PaddingValues(horizontal = horizontalPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> "${def.key}_${recommendItemKey(it)}" }) { _, item ->
                        EmbyStoryStillCard(item = item, width = cardW, onClick = { onOpen(item) })
                    }
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun CompanyUniverseSection(
    companies: List<EntryDef>,
    backdrops: Map<String, String>,
    horizontalPad: Dp,
    onOpenCompany: (EntryDef) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp),
    ) {
        EmbySectionHeader(
            title = "影业与动画厂牌",
            subtitle = "电影 · 剧集 · 顶级动画制作社",
            horizontalPad = horizontalPad,
        )
        Spacer(Modifier.height(12.dp))
        if (windowLayout().portrait) {
            PortraitBrandShowcase(companies, backdrops, horizontalPad, company = true, onOpen = onOpenCompany)
        } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(companies, key = { it.key }) { entry ->
                CompanyUniverseCard(
                    entry = entry,
                    backdropUrl = backdrops[entry.key],
                    onClick = { onOpenCompany(entry) },
                )
            }
        }
        }
    }
}

@Composable
private fun TheaterDeckSection(
    decks: List<ShelfDef>,
    sectionItems: Map<String, List<RecommendItem>>,
    horizontalPad: Dp,
    onOpenDeck: (ShelfDef) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp),
    ) {
        EmbySectionHeader(
            title = "国产招牌剧场",
            subtitle = "迷雾 · 白夜 · X 剧场 · 恋恋 · 季风全收录",
            horizontalPad = horizontalPad,
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(decks, key = { it.key }) { deck ->
                FanSpreadDeckCard(
                    shelf = deck,
                    items = sectionItems[deck.key].orEmpty(),
                    onClick = { onOpenDeck(deck) },
                )
            }
        }
    }
}

@Composable
private fun CollectorDeckSection(
    decks: List<ShelfDef>,
    sectionItems: Map<String, List<RecommendItem>>,
    horizontalPad: Dp,
    onOpenDeck: (ShelfDef) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp),
    ) {
        EmbySectionHeader(
            title = "口碑典藏片单",
            subtitle = "影史电影 · 动画神作 · 全球高分剧集",
            horizontalPad = horizontalPad,
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(decks, key = { it.key }) { deck ->
                FanSpreadDeckCard(
                    shelf = deck,
                    items = sectionItems[deck.key].orEmpty(),
                    onClick = { onOpenDeck(deck) },
                )
            }
        }
    }
}

@Composable
private fun PrismStudiosSection(
    studios: List<EntryDef>,
    backdrops: Map<String, String>,
    horizontalPad: Dp,
    onOpenStudio: (EntryDef) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp),
    ) {
        EmbySectionHeader(
            title = "流媒体厂牌",
            subtitle = "海外旗舰与国内五大平台热剧综艺",
            horizontalPad = horizontalPad,
        )
        Spacer(Modifier.height(12.dp))
        if (windowLayout().portrait) {
            PortraitBrandShowcase(studios, backdrops, horizontalPad, company = false, onOpen = onOpenStudio)
        } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(studios, key = { it.key }) { entry ->
                PrismStudioTile(
                    entry = entry,
                    backdropUrl = backdrops[entry.key],
                    onClick = { onOpenStudio(entry) },
                )
            }
        }
        }
    }
}

/** Four complete brands per portrait spread; fixed outer gutters, no cropped labels. */
@Composable
private fun PortraitBrandShowcase(
    entries: List<EntryDef>,
    backdrops: Map<String, String>,
    horizontalPad: Dp,
    company: Boolean,
    onOpen: (EntryDef) -> Unit,
) {
    if (entries.isEmpty()) return
    val spreads = remember(entries) { entries.chunked(4) }
    val pager = rememberPagerState(pageCount = { spreads.size })
    val c = Prism.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pager,
            key = { spreads[it].first().key },
            modifier = Modifier.fillMaxWidth().height(if (company) 234.dp else 218.dp),
            verticalAlignment = Alignment.Top,
        ) { page ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPad),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                spreads[page].chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { entry ->
                            PortraitBrandCard(
                                entry = entry,
                                backdropUrl = backdrops[entry.key],
                                company = company,
                                onClick = { onOpen(entry) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (spreads.size > 1) {
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(spreads.size) { page ->
                    Box(Modifier.width(if (page == pager.currentPage) 16.dp else 5.dp)
                        .height(3.dp).clip(RoundedCornerShape(2.dp))
                        .background(c.textPrimary.copy(alpha = if (page == pager.currentPage) .65f else .16f)))
                }
            }
        }
    }
}
