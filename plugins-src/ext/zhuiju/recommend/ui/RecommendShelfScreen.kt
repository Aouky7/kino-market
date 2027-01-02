package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendCatalog
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfArchetype
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfStyle
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.recommendItemKey
import com.github.tvbox.osc.mobile.ui.adaptive.adaptiveColumns
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.posterColumns
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import java.util.Locale

private enum class ShelfEntranceMotion {
    CENTER_DEAL,
    SHUTTER_REVEAL,
    ORBITAL,
    RISING,
    LIGHT_RAIL;

    companion object {
        /** Stable per shelf across sessions and orientations. */
        fun forShelf(key: String): ShelfEntranceMotion {
            val index = (key.hashCode() and Int.MAX_VALUE) % values().size
            return values()[index]
        }
    }
}

/**
 * 原生浅/深双主题 + 竖屏/横屏独立定制的画廊级二级页：
 *
 * 竖屏（Portrait）：
 * 1. WIDESCREEN_GALLERY：#1 宽幕官方 Logo 领衔 + 2 列 16:9 纯净剧照网格
 * 2. DOUBAN_GALLERY：3 列无边框悬浮海报画廊
 * 3. STUDIO_PORTAL：厂牌头幕 + 3 列纯净海报网格
 *
 * 横屏（Landscape / Split）：彻底摒弃拉伸竖屏，为宽屏重新构建三种空间布局：
 * 1. WIDESCREEN_GALLERY：单行紧凑顶栏 + 左右分栏电影焦点卡（左 56% 宽幕剧照 / 右 44% 简介元信息，高度锁控在 208dp）+ 下方 3-4 列 16:9 剧照矩阵
 * 2. DOUBAN_GALLERY：左固定编辑侧栏（返回键 + 3 卡扇形封面预览 + 标题导语）+ 右 5 列全高无边框海报墙
 * 3. STUDIO_PORTAL：
 *    - 流媒体厂牌：左全高沉浸品牌立柱（背图光爆 + 返回键 + 品牌字标）+ 右 5 列纯净海报库
 *    - 电影 / 动漫：单行紧凑顶栏 + 6 列全宽影院海报墙（一屏直览 12 部作品）
 */
@Composable
internal fun RecommendShelfScreen(
    shelf: ShelfDef,
    studioBackdrop: String? = null,
    bottomInset: PaddingValues,
    onBack: () -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val c = Prism.colors
    val layout = windowLayout()
    val landscape = layout.landscape
    val useSplit = layout.split
    val accent = Color(shelf.accent)
    val horizontalPad = if (landscape) 26.dp else 18.dp
    val galleryState = rememberLazyGridState()
    val archetype = shelf.archetype
    val entranceMotion = remember(shelf.key) { ShelfEntranceMotion.forShelf(shelf.key) }
    val motionFactor = com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig.current.motion.factor
    val motionEnabled = motionFactor > 0f
    val isStudioBanner = shelf.style == ShelfStyle.STUDIO_PORTAL

    // 横屏分栏模式（左侧独立编辑栏/品牌立柱自带返回键，无需再叠全宽顶栏占垂直高度）
    val usesLeftRail = useSplit && (archetype == ShelfArchetype.DOUBAN_GALLERY || isStudioBanner)

    val pager = remember(shelf.key) {
        val loadPage = RecommendCatalog.pageLoader(
            shelf, pageSize = 24,
            withLogo = archetype == ShelfArchetype.WIDESCREEN_GALLERY,
            logoLimit = 6,
        )
        ShelfPager<RecommendItem>(keyOf = ::recommendItemKey) { page ->
            loadPage(page)?.let { ShelfBatch(it.items, it.hasMore) }
        }
    }
    val items = pager.items
    val loading = !pager.initialized
    val loadingMore = pager.initialized && pager.loading
    val scope = rememberCoroutineScope()
    val playedEntrance = remember(shelf.key) { HashSet<Int>() }

    val stageEnter = remember(shelf.key) { Animatable(if (motionEnabled) 0f else 1f) }
    val dealDeckAlpha = remember(shelf.key) { Animatable(0f) }
    var dealDeckPlayed by remember(shelf.key) { mutableStateOf(false) }
    LaunchedEffect(shelf.key, motionFactor, entranceMotion) {
        if (!motionEnabled) {
            stageEnter.snapTo(1f)
        } else {
            stageEnter.snapTo(0f)
            val duration = (360f * motionFactor).toInt().coerceAtLeast(1)
            when (entranceMotion) {
                ShelfEntranceMotion.CENTER_DEAL -> stageEnter.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
                ShelfEntranceMotion.SHUTTER_REVEAL -> stageEnter.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
                ShelfEntranceMotion.ORBITAL -> stageEnter.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 260f))
                ShelfEntranceMotion.RISING -> stageEnter.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
                ShelfEntranceMotion.LIGHT_RAIL -> stageEnter.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
            }
        }
    }
    LaunchedEffect(shelf.key, loading, items.isEmpty(), motionFactor) {
        if (motionEnabled && entranceMotion == ShelfEntranceMotion.CENTER_DEAL && !loading && items.isNotEmpty() && !dealDeckPlayed) {
            dealDeckPlayed = true
            dealDeckAlpha.snapTo(1f)
            delay((110L * motionFactor).toLong())
            dealDeckAlpha.animateTo(0f, tween((340f * motionFactor).toInt().coerceAtLeast(1)))
        } else if (!motionEnabled) {
            dealDeckAlpha.snapTo(0f)
        }
    }

    LaunchedEffect(pager) { pager.load() }

    suspend fun loadNextPage() { if (pager.initialized) pager.load() }

    val heroArt = studioBackdrop?.takeIf { it.isNotBlank() }
        ?: items.firstOrNull()?.let { it.fullBackdropPath.ifEmpty { it.fullPosterPath } }

    var headerHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val topClearance = if (headerHeightPx > 0) with(density) { headerHeightPx.toDp() } + 6.dp
    else if (landscape) 66.dp else 104.dp
    val bottomClearance = bottomNavClearance(16.dp + bottomInset.calculateBottomPadding())

    Box(
        Modifier
            .fillMaxSize()
            .background(if (c.wallpaper) Color.Transparent else c.canvas)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        ArchetypePrismBackdrop(
            archetype = archetype,
            accent = accent,
            artUrl = heroArt,
            enterProgress = stageEnter.value,
        )

        val contentModifier = Modifier
            .fillMaxSize()
            .tabContentPadding()
            .graphicsLayer {
                val p = stageEnter.value
                alpha = p
                when (entranceMotion) {
                    ShelfEntranceMotion.CENTER_DEAL -> {
                        scaleX = 0.985f + 0.015f * p
                        scaleY = 0.985f + 0.015f * p
                    }
                    ShelfEntranceMotion.SHUTTER_REVEAL -> {
                        val direction = if ((shelf.key.hashCode() and 1) == 0) -1f else 1f
                        translationX = (1f - p) * direction * 26f
                    }
                    ShelfEntranceMotion.ORBITAL -> {
                        val s = 0.965f + 0.035f * p
                        scaleX = s
                        scaleY = s
                        rotationZ = (1f - p) * 0.5f
                    }
                    ShelfEntranceMotion.RISING -> translationY = (1f - p) * 24f
                    ShelfEntranceMotion.LIGHT_RAIL -> {
                        val direction = if ((shelf.key.hashCode() and 1) == 0) 1f else -1f
                        translationX = (1f - p) * direction * 24f
                    }
                }
            }

        when {
            // 横屏左右分栏（豆瓣榜单 / 典藏片单 / 流媒体厂牌）
            usesLeftRail -> {
                LandscapeSplitPosterLayout(
                    shelf = shelf,
                    isBrandMonolith = isStudioBanner,
                    studioBackdrop = studioBackdrop,
                    items = items,
                    loading = loading,
                    accent = accent,
                    bottomClearance = bottomClearance,
                    loadingMore = loadingMore,
                    playedEntrance = playedEntrance,
                    onBack = onBack,
                    onLoadMore = { loadNextPage() },
                    onOpen = onOpen,
                    entranceMotion = entranceMotion,
                    motionFactor = motionFactor,
                    modifier = contentModifier,
                )
            }
            loading -> {
                ArchetypeLoadingSkeleton(
                    archetype = archetype,
                    landscape = landscape,
                    horizontalPad = horizontalPad,
                    topClearance = topClearance,
                )
            }
            items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无可展示内容", color = c.textSecondary, fontSize = 14.sp)
                }
            }
            archetype == ShelfArchetype.WIDESCREEN_GALLERY -> {
                WidescreenBackdropGallery(
                    gridState = galleryState,
                    entranceKey = shelf.key,
                    items = items,
                    accent = accent,
                    landscape = landscape,
                    horizontalPad = horizontalPad,
                    topClearance = topClearance,
                    bottomClearance = bottomClearance,
                    loadingMore = loadingMore,
                    playedEntrance = playedEntrance,
                    entranceMotion = entranceMotion,
                    motionFactor = motionFactor,
                    onLoadMore = { loadNextPage() },
                    onOpen = onOpen,
                    modifier = contentModifier,
                )
            }
            archetype == ShelfArchetype.DOUBAN_GALLERY -> {
                DoubanFramedGallery(
                    gridState = galleryState,
                    entranceKey = shelf.key,
                    items = items,
                    accent = accent,
                    landscape = landscape,
                    horizontalPad = horizontalPad,
                    topClearance = topClearance,
                    bottomClearance = bottomClearance,
                    loadingMore = loadingMore,
                    playedEntrance = playedEntrance,
                    entranceMotion = entranceMotion,
                    motionFactor = motionFactor,
                    onLoadMore = { loadNextPage() },
                    onOpen = onOpen,
                    modifier = contentModifier,
                )
            }
            else -> {
                StudioCleanPosterGallery(
                    gridState = galleryState,
                    shelf = shelf,
                    studioBackdrop = studioBackdrop,
                    items = items,
                    accent = accent,
                    landscape = landscape,
                    horizontalPad = horizontalPad,
                    topClearance = topClearance,
                    bottomClearance = bottomClearance,
                    loadingMore = loadingMore,
                    playedEntrance = playedEntrance,
                    entranceMotion = entranceMotion,
                    motionFactor = motionFactor,
                    onLoadMore = { loadNextPage() },
                    onOpen = onOpen,
                    modifier = contentModifier,
                )
            }
        }

        if (pager.error || pager.needsContinue) {
            Text(
                text = if (pager.error) "加载失败 · 点击重试" else "继续加载更多",
                color = c.textPrimary,
                fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .tabContentPadding()
                    .padding(bottom = bottomClearance + 8.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.surface)
                    .border(0.6.dp, c.hairline, RoundedCornerShape(24.dp))
                    .clickable { scope.launch { pager.load(manual = true) } }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        if (dealDeckAlpha.value > 0.01f) {
            CardDealPosterStack(
                items = items.take(3),
                accent = accent,
                landscape = landscape,
                alpha = dealDeckAlpha.value,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        // 非分栏模式显示悬浮极简顶栏（横屏为紧凑单行顶栏，竖屏保留双行呼吸顶栏）
        if (!usesLeftRail) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { headerHeightPx = it.height }
                    .drawBehind {
                        if (landscape) {
                            drawRect(Brush.verticalGradient(
                                0f to c.canvas.copy(alpha = 0.95f),
                                0.78f to c.canvas.copy(alpha = 0.80f),
                                1f to Color.Transparent,
                            ))
                        } else {
                            val fraction = if (galleryState.firstVisibleItemIndex > 0) 1f else
                                (galleryState.firstVisibleItemScrollOffset / 18.dp.toPx()).coerceIn(0f, 1f)
                            drawRect(c.canvas.copy(alpha = fraction))
                            drawLine(c.hairline, Offset(0f, size.height), Offset(size.width, size.height),
                                strokeWidth = 1.dp.toPx(), alpha = fraction)
                        }
                    }
                    .tabContentPadding()
                    .statusBarsPadding()
                    .padding(horizontal = horizontalPad, vertical = if (landscape) 8.dp else 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismGlassCircleButton(hazeState = null, onClick = onBack, size = if (landscape) 36.dp else 38.dp) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = c.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    if (landscape) {
                        // 横屏紧凑单行：标题 · 副标题 与右侧数量同一基线，绝不浪费竖向高度
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = shelf.title,
                                color = c.textPrimary,
                                fontSize = 18.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.25).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (shelf.subtitle.isNotBlank()) {
                                Text(
                                    text = "  ·  ${shelf.subtitle}",
                                    color = c.textSecondary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        if (items.isNotEmpty()) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "已加载 ${items.size} 部",
                                color = c.textMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    } else {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = shelf.title,
                                color = c.textPrimary,
                                fontSize = if (isStudioBanner) 17.sp else 19.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.25).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (shelf.subtitle.isNotBlank()) {
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = shelf.subtitle,
                                    color = c.textSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 横屏专属左右分栏布局（Apple TV+ / iPadOS 画廊范式）：
 * - 左侧固定 238dp：
 *   - 厂牌模式：全高沉浸品牌立柱（剧照背图 + 品牌色流光 + 左上角毛玻璃返回 + 底部品牌字标）
 *   - 豆瓣 / 典藏模式：通透编辑侧栏（返回键 + 3 卡扇形封面缩略 + 醒目标题 + 品牌细线 + 副标题 + 数量）
 * - 右侧全高滚动：自适应 4-6 列（1920x1080 稳居 5 列）无边框 2:3 海报墙，顶边直通状态栏下沿，一屏直览两整排以上！
 */
@Composable
private fun LandscapeSplitPosterLayout(
    shelf: ShelfDef,
    isBrandMonolith: Boolean,
    studioBackdrop: String?,
    items: List<RecommendItem>,
    loading: Boolean,
    accent: Color,
    bottomClearance: Dp,
    loadingMore: Boolean,
    playedEntrance: MutableSet<Int>,
    entranceMotion: ShelfEntranceMotion,
    motionFactor: Float,
    onBack: () -> Unit,
    onLoadMore: suspend () -> Unit,
    onOpen: (RecommendItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val isDouban = shelf.archetype == ShelfArchetype.DOUBAN_GALLERY
    val previewPosterWidthPx = with(LocalDensity.current) { 160.dp.roundToPx() }

    Row(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        if (isBrandMonolith) {
            LandscapeStudioMonolithRail(
                shelf = shelf,
                backdropUrl = studioBackdrop ?: items.firstOrNull()?.heroArtUrl(),
                previewPosters = items.take(4).map { it.cardPosterUrl(previewPosterWidthPx) }.filter { it.isNotEmpty() },
                itemCount = items.size,
                accent = accent,
                onBack = onBack,
            )
        } else {
            LandscapeEditorialRail(
                shelf = shelf,
                previewPosters = items.take(6).map { it.cardPosterUrl(previewPosterWidthPx) }.filter { it.isNotEmpty() },
                itemCount = items.size,
                accent = accent,
                onBack = onBack,
            )
            // 柔和渐隐竖向分割线
            Box(
                modifier = Modifier
                    .padding(vertical = 22.dp)
                    .width(0.75.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.14f to c.hairline,
                            0.86f to c.hairline,
                            1f to Color.Transparent,
                        ),
                    ),
            )
        }

        // 右侧全高画廊舞台
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            val gridHPad = 20.dp
            val maxCols = if (windowLayout().widthDp >= 1_600) 6 else 5
            val minCols = if (maxWidth < 520.dp) 3 else 4
            val cols = posterColumns(
                available = (maxWidth - gridHPad * 2).coerceAtLeast(320.dp),
                portrait = 3,
                cell = 136.dp,
            ).coerceIn(minCols, maxCols)

            when {
                loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = gridHPad, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        repeat(3) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(cols) {
                                    PrismShimmer(
                                        Modifier.weight(1f).aspectRatio(2f / 3f),
                                        RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可展示内容", color = c.textSecondary, fontSize = 14.sp)
                    }
                }
                else -> {
                    val gridState = rememberLazyGridState()
                    ShelfLoadMoreEffect(gridState, items.size, cols, onLoadMore)

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = gridHPad,
                            end = 24.dp,
                            top = 14.dp,
                            bottom = bottomClearance,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(items, key = { _, it -> "ls_${shelf.key}_${recommendItemKey(it)}" }) { idx, item ->
                            ArchetypeStaggerEntrance(index = idx, entranceKey = shelf.key, entranceMotion = entranceMotion, cols = cols, played = playedEntrance, motionFactor = motionFactor) {
                                if (isDouban) {
                                    DoubanBorderlessPosterCard(item = item, onClick = { onOpen(item) })
                                } else {
                                    StudioPosterTile(item = item, onClick = { onOpen(item) })
                                }
                            }
                        }
                        if (loadingMore) {
                            item(span = { GridItemSpan(cols) }) {
                                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 横屏左侧固定编辑栏（豆瓣榜单 / 典藏片单 / 热播综艺） */
@Composable
private fun LandscapeEditorialRail(
    shelf: ShelfDef,
    previewPosters: List<String>,
    itemCount: Int,
    accent: Color,
    onBack: () -> Unit,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    Box(
        modifier = Modifier
            .width(244.dp)
            .fillMaxHeight()
            .background(if (c.isDark) Color(0xFF0A0E18) else c.canvas),
    ) {
        previewPosters.firstOrNull()?.let { backdrop ->
            AsyncImage(
                model = rememberPicModelFade(backdrop),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (c.isDark) 0.14f else 0.055f },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                if (c.isDark) {
                    Brush.verticalGradient(
                        0f to Color(0xAA080C16),
                        0.38f to Color(0xCC0A0E18),
                        1f to Color(0xFF090C14),
                    )
                } else {
                    Brush.verticalGradient(
                        0f to c.canvas.copy(alpha = 0.34f),
                        0.48f to c.canvas.copy(alpha = 0.70f),
                        1f to c.canvas.copy(alpha = 0.93f),
                    )
                },
            ),
        )
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.82f, size.height * 0.38f)
            val radius = size.minDimension * 0.38f
            drawCircle(
                color = accent.copy(alpha = if (c.isDark) 0.10f else 0.045f),
                radius = radius,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = accent.copy(alpha = if (c.isDark) 0.07f else 0.025f),
                radius = radius * 1.24f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
            drawLine(
                color = if (c.isDark) accent.copy(alpha = 0.18f) else c.hairline,
                start = Offset(size.width - 1.dp.toPx(), 0f),
                end = Offset(size.width - 1.dp.toPx(), size.height),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.34f), CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (shelf.source is com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfSource.DoubanDoulist) "国产招牌剧场" else "精选片单",
                        color = if (c.isDark) Color.White.copy(alpha = 0.90f) else c.textPrimary,
                        fontSize = if (tabletLandscape) 14.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            CuratedPosterWall(
                posters = previewPosters,
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(218.dp),
            )
            Spacer(Modifier.height(17.dp))
            Text(
                text = shelf.title,
                color = if (c.isDark) Color.White else c.textPrimary,
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 29.sp,
                letterSpacing = (-0.4).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.16f)))),
            )
            if (shelf.subtitle.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = shelf.subtitle,
                    color = c.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.weight(1f))
            if (itemCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = itemCount.toString().padStart(2, '0'),
                        color = accent,
                        fontSize = 48.sp,
                        lineHeight = 48.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-2).sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "部作品",
                        color = if (c.isDark) Color.White.copy(alpha = 0.82f) else c.textSecondary,
                        fontSize = if (tabletLandscape) 13.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
        }
    }
}

/** A compact contact wall built from real covers, giving curated lists a distinct identity. */
@Composable
private fun CuratedPosterWall(
    posters: List<String>,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    if (c.isDark) {
                        listOf(Color(0xFF101827), accent.copy(alpha = 0.24f), Color(0xFF10111B))
                    } else {
                        listOf(c.surface, accent.copy(alpha = 0.10f), c.surfaceAlt)
                    },
                ),
            )
            .border(0.8.dp, if (c.isDark) accent.copy(alpha = 0.24f) else accent.copy(alpha = 0.14f), shape),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.52f, size.height * 0.50f)
            val radius = size.minDimension * 0.44f
            drawCircle(
                color = accent.copy(alpha = if (c.isDark) 0.13f else 0.07f),
                radius = radius,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
            drawLine(
                color = if (c.isDark) Color.White.copy(alpha = 0.10f) else c.hairline,
                start = Offset(14.dp.toPx(), size.height - 12.dp.toPx()),
                end = Offset(size.width - 14.dp.toPx(), 12.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }
        val rows = posters.take(6).chunked(3)
        if (rows.isEmpty()) {
            // Keep the illuminated frame as the empty state without adding a text label.
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEachIndexed { index, poster ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(0.70f)
                                    .graphicsLayer {
                                        rotationZ = when (index) {
                                            0 -> -1.5f
                                            2 -> 1.5f
                                            else -> 0f
                                        }
                                    }
                                    .shadow(7.dp, RoundedCornerShape(8.dp), spotColor = c.shadowSpot)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        0.7.dp,
                                        if (c.isDark) Color.White.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.82f),
                                        RoundedCornerShape(8.dp),
                                    ),
                            ) {
                                AsyncImage(
                                    model = rememberPicModelFade(poster),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Three real covers form a compact, layered collection cover with soft studio lighting. */
@Composable
private fun LayeredPosterShowcase(
    posters: List<String>,
    accent: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFF0C1320),
                        accent.copy(alpha = if (dark) 0.34f else 0.25f),
                        Color(0xFF10111B),
                    ),
                ),
            )
            .border(0.8.dp, accent.copy(alpha = 0.40f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.56f)
            val radius = size.minDimension * 0.38f
            drawCircle(
                color = accent.copy(alpha = 0.22f),
                radius = radius,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = radius * 1.24f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
        }
        val first = posters.getOrNull(0)
        val second = posters.getOrNull(1)
        val third = posters.getOrNull(2)
        if (third != null) {
            PosterWallCover(third, width = 82.dp, height = 124.dp, rotation = 10f, x = 52.dp, dark = dark)
        }
        if (second != null) {
            PosterWallCover(second, width = 86.dp, height = 130.dp, rotation = -10f, x = (-52).dp, dark = dark)
        }
        if (first != null) {
            PosterWallCover(first, width = 108.dp, height = 162.dp, rotation = 0f, x = 0.dp, dark = dark, primary = true)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("COLLECTION", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Spacer(Modifier.height(8.dp))
                Text("精选片单", color = c.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun BoxScope.PosterWallCover(
    url: String,
    width: Dp,
    height: Dp,
    rotation: Float,
    x: Dp,
    dark: Boolean,
    primary: Boolean = false,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(x = x, y = if (primary) 0.dp else 3.dp)
            .graphicsLayer { rotationZ = rotation }
            .shadow(if (primary) 13.dp else 7.dp, shape, spotColor = c.shadowSpot)
            .clip(shape)
            .background(c.surfaceAlt)
            .border(
                width = if (primary) 1.dp else 0.6.dp,
                color = Color.White.copy(alpha = if (dark) 0.32f else if (primary) 0.92f else 0.70f),
                shape = shape,
            )
            .size(width, height),
    ) {
        AsyncImage(
            model = rememberPicModelFade(url),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 横屏左侧流媒体厂牌全高沉浸立柱（Netflix / Apple TV+ / HBO / Disney+ 等） */
@Composable
private fun LandscapeStudioMonolithRail(
    shelf: ShelfDef,
    backdropUrl: String?,
    previewPosters: List<String>,
    itemCount: Int,
    accent: Color,
    onBack: () -> Unit,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = Modifier
            .width(252.dp)
            .fillMaxHeight()
            .padding(start = 24.dp, end = 6.dp, top = 14.dp, bottom = 22.dp)
            .shadow(if (c.isDark) 10.dp else 16.dp, shape, ambientColor = accent.copy(alpha = 0.28f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(Color(0xFF10131C))
            .border(0.8.dp, accent.copy(alpha = 0.36f), shape),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModelFade(backdropUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.44f },
            )
        }
        // 底部沉浸暗幕 + 顶部品牌光晕
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to accent.copy(alpha = 0.30f),
                        0.38f to Color(0x660E1018),
                        0.72f to Color(0xD60C0E16),
                        1f to Color(0xFA0A0C12),
                    ),
                ),
        )

        LayeredPosterShowcase(
            posters = previewPosters,
            accent = accent,
            dark = true,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(start = 12.dp, end = 12.dp, top = 56.dp)
                .fillMaxWidth()
                .height(202.dp),
        )

        // 左上角深色毛玻璃返回按钮
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.40f))
                .border(0.7.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

        // 底部品牌字标与导语
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
        ) {
            BrandLogo(
                shelf = shelf,
                modifier = Modifier.fillMaxWidth().height(34.dp),
                tint = Color.White,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = shelf.title,
                color = Color.White,
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.35).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .width(30.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            if (shelf.subtitle.isNotBlank()) {
                Spacer(Modifier.height(9.dp))
                Text(
                    text = shelf.subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (itemCount > 0) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "$itemCount 部馆藏作品",
                    color = Color.White.copy(alpha = 0.52f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * 原型 1：Emby 宽幕剧照画廊
 * - 竖屏：#1 全宽 16:9 Logo 领衔卡 + 2 列纯净 16:9 剧照网格
 * - 横屏：#1 左右分栏影院焦点卡（210dp 黄金高度，绝不撑爆整屏！）+ 自适应 3-4 列 16:9 剧照网格
 */
@Composable
private fun WidescreenBackdropGallery(
    gridState: LazyGridState,
    entranceKey: String,
    items: List<RecommendItem>,
    accent: Color,
    landscape: Boolean,
    horizontalPad: Dp,
    topClearance: Dp,
    bottomClearance: Dp,
    loadingMore: Boolean,
    playedEntrance: MutableSet<Int>,
    entranceMotion: ShelfEntranceMotion,
    motionFactor: Float,
    onLoadMore: suspend () -> Unit,
    onOpen: (RecommendItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val cols = if (landscape) {
            adaptiveColumns(
                available = (maxWidth - horizontalPad * 2).coerceAtLeast(480.dp),
                minCell = 232.dp,
                spacing = 14.dp,
                min = 3,
                max = 4,
            )
        } else {
            2
        }
        ShelfLoadMoreEffect(gridState, items.size, cols, onLoadMore)

        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = topClearance,
                bottom = bottomClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (landscape) 14.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (landscape) 18.dp else 16.dp),
        ) {
            items.firstOrNull()?.let { lead ->
                item(key = "ws_lead_${lead.id}", span = { GridItemSpan(cols) }) {
                    ArchetypeStaggerEntrance(index = 0, entranceKey = entranceKey, entranceMotion = entranceMotion, cols = cols, played = playedEntrance, motionFactor = motionFactor) {
                        if (landscape) {
                            WidescreenLandscapeLeadFeature(
                                item = lead,
                                accent = accent,
                                onClick = { onOpen(lead) },
                            )
                        } else {
                            WidescreenLeadFeature(item = lead, onClick = { onOpen(lead) })
                        }
                    }
                }
            }
            val rest = items.drop(1)
            itemsIndexed(rest, key = { _, it -> "ws_item_${recommendItemKey(it)}" }) { idx, item ->
                ArchetypeStaggerEntrance(index = idx + 1, entranceKey = entranceKey, entranceMotion = entranceMotion, cols = cols, played = playedEntrance, motionFactor = motionFactor) {
                    WidescreenCleanTile(item = item, onClick = { onOpen(item) })
                }
            }
            if (loadingMore) {
                item(span = { GridItemSpan(cols) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

/** 横屏宽幕页专属：左右分栏影院焦点卡（左 54% 纯净 16:9 剧照+Logo / 右 46% 标题评分简介，高度锁控在 208dp） */
@Composable
private fun WidescreenLandscapeLeadFeature(
    item: RecommendItem,
    accent: Color,
    onClick: () -> Unit,
) {
    val c = Prism.colors
    val meta = remember(item.id) { parseItemMeta(item) }
    val cardShape = RoundedCornerShape(20.dp)
    val art = item.heroArtUrl()
    val logo = item.fullLogoPath
    var logoFailed by remember(item.id, logo) { mutableStateOf(false) }
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(208.dp)
            .prismPressScale(0.99f)
            .shadow(if (c.isDark) 10.dp else 14.dp, cardShape, spotColor = c.shadowSpot)
            .clip(cardShape)
            .background(c.surface)
            .border(0.65.dp, c.hairline, cardShape)
            .clickable(onClick = onClick),
    ) {
        // 左侧宽幕剧照（带右下渐融 + 官方透明 Logo）
        Box(
            modifier = Modifier
                .weight(0.54f)
                .fillMaxHeight()
                .background(c.surfaceAlt),
        ) {
            AsyncImage(
                model = rememberPicModelFade(art),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            if (logo.isNotEmpty() && !logoFailed) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.50f to Color.Transparent,
                                1f to Color(0xC2080A10),
                            ),
                        ),
                )
                AsyncImage(
                    model = rememberPicModelFade(logo),
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .fillMaxWidth(0.60f)
                        .heightIn(max = 46.dp),
                )
            }
        }

        // 右侧清爽编排信息区
        Column(
            modifier = Modifier
                .weight(0.46f)
                .fillMaxHeight()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "FEATURED · NO.1",
                color = accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title,
                color = c.textPrimary,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 26.sp,
                letterSpacing = (-0.3).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (score != null) {
                    Icon(Icons.Rounded.Star, null, tint = c.gold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = String.format(Locale.US, "%.1f", score),
                        color = c.gold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val metaText = buildList {
                    if (meta.year.isNotEmpty()) add(meta.year)
                    if (meta.genres.isNotEmpty()) add(meta.genres.take(2).joinToString(" / "))
                    else if (meta.region.isNotEmpty()) add(meta.region)
                }.joinToString(" · ")
                if (metaText.isNotEmpty()) {
                    Text(
                        text = if (score != null) "  ·  $metaText" else metaText,
                        color = c.textSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val blurb = item.description?.trim()?.takeIf { it.isNotBlank() } ?: meta.heroLine()
            if (blurb.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = blurb,
                    color = c.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WidescreenLeadFeature(item: RecommendItem, onClick: () -> Unit) {
    val c = Prism.colors
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(18.dp)
    val art = item.heroArtUrl()
    val logo = item.fullLogoPath
    var logoFailed by remember(item.id, logo) { mutableStateOf(false) }
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .prismPressScale(0.985f)
            .clip(shape)
            .background(if (c.wallpaper) c.surface else Color.Transparent)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(if (c.isDark) 10.dp else 14.dp, shape, spotColor = c.shadowSpot)
                .clip(shape)
                .background(c.surfaceAlt)
                .border(0.6.dp, c.hairline, shape),
        ) {
            AsyncImage(
                model = rememberPicModelFade(art),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            if (logo.isNotEmpty() && !logoFailed) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.52f to Color.Transparent,
                                1f to Color(0xBD090A10),
                            ),
                        ),
                )
                AsyncImage(
                    model = rememberPicModelFade(logo),
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .fillMaxWidth(0.58f)
                        .heightIn(max = 44.dp),
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (c.wallpaper) 14.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.title,
                color = c.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (score != null) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.Star, null, tint = c.gold, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text(String.format(Locale.US, "%.1f", score), color = c.gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        val blurb = item.description?.trim()?.takeIf { it.isNotBlank() } ?: meta.heroLine()
        if (blurb.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = blurb,
                color = c.textSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = if (c.wallpaper) 14.dp else 2.dp),
            )
        }
        if (c.wallpaper) Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun GalleryTitle(title: String, fontSize: androidx.compose.ui.unit.TextUnit) {
    val landscape = windowLayout().landscape
    Text(
        text = title,
        color = Prism.colors.textPrimary,
        fontSize = fontSize,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        lineHeight = if (landscape) androidx.compose.ui.unit.TextUnit.Unspecified else 17.sp,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun WidescreenCleanTile(item: RecommendItem, onClick: () -> Unit) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(13.dp)
    val art = item.heroArtUrl()
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(if (c.isDark) 6.dp else 9.dp, shape, spotColor = c.shadowSpot)
                .clip(shape)
                .background(c.surfaceAlt)
                .border(0.55.dp, c.hairline, shape),
        ) {
            AsyncImage(
                model = rememberPicModelFade(art),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(7.dp))
        GalleryTitle(item.title, if (tabletLandscape) 15.5.sp else 13.5.sp)
        Spacer(Modifier.height(2.dp))
        val sub = buildList {
            if (meta.year.isNotEmpty()) add(meta.year)
            if (score != null) add(String.format(Locale.US, "★ %.1f", score))
        }.joinToString(" · ")
        Text(
            text = sub.ifEmpty { " " },
            color = c.textMuted,
            fontSize = if (tabletLandscape) 13.sp else 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 原型 2：豆瓣口碑画廊（竖屏 3 列悬浮海报；横屏走上方 LandscapeSplitPosterLayout 左右分栏）
 */
@Composable
private fun DoubanFramedGallery(
    gridState: LazyGridState,
    entranceKey: String,
    items: List<RecommendItem>,
    accent: Color,
    landscape: Boolean,
    horizontalPad: Dp,
    topClearance: Dp,
    bottomClearance: Dp,
    loadingMore: Boolean,
    playedEntrance: MutableSet<Int>,
    entranceMotion: ShelfEntranceMotion,
    motionFactor: Float,
    onLoadMore: suspend () -> Unit,
    onOpen: (RecommendItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cols = if (landscape) 5 else 3
    ShelfLoadMoreEffect(gridState, items.size, cols, onLoadMore)

    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        state = gridState,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = horizontalPad,
            end = horizontalPad,
            top = topClearance,
            bottom = bottomClearance,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        itemsIndexed(items, key = { _, it -> "db_${recommendItemKey(it)}" }) { idx, item ->
            ArchetypeStaggerEntrance(index = idx, entranceKey = entranceKey, entranceMotion = entranceMotion, cols = cols, played = playedEntrance, motionFactor = motionFactor) {
                DoubanBorderlessPosterCard(item = item, onClick = { onOpen(item) })
            }
        }
        if (loadingMore) {
            item(span = { GridItemSpan(cols) }) {
                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                }
            }
        }
    }
}

/** 无白框、无贴纸的纯净悬浮海报卡 */
@Composable
private fun DoubanBorderlessPosterCard(item: RecommendItem, onClick: () -> Unit) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val posterShape = RoundedCornerShape(12.dp)
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }
    val isDouban = item.doubanRating != null && item.doubanRating > 0
    val posterWidthPx = with(LocalDensity.current) { 140.dp.roundToPx() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(if (c.isDark) 6.dp else 10.dp, posterShape, spotColor = c.shadowSpot)
                .clip(posterShape)
                .background(c.surfaceAlt)
                .border(0.55.dp, c.hairline, posterShape),
        ) {
            AsyncImage(
                model = rememberPicModelFade(item.cardPosterUrl(posterWidthPx)),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(7.dp))
        GalleryTitle(item.title, if (tabletLandscape) 16.sp else 13.sp)
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (meta.year.isNotEmpty()) {
                Text(
                    text = meta.year,
                    color = c.textMuted,
                    fontSize = if (tabletLandscape) 14.sp else 11.sp,
                    maxLines = 1,
                )
            }
            if (score != null) {
                if (meta.year.isNotEmpty()) {
                    Text(" · ", color = c.textMuted, fontSize = if (tabletLandscape) 14.sp else 11.sp)
                }
                if (!isDouban) {
                    Icon(Icons.Rounded.Star, null, tint = c.gold, modifier = Modifier.size(if (tabletLandscape) 13.dp else 11.dp))
                    Spacer(Modifier.width(if (tabletLandscape) 3.dp else 2.dp))
                }
                Text(
                    text = if (isDouban) String.format(Locale.US, "%.1f分", score) else String.format(Locale.US, "%.1f", score),
                    color = if (isDouban) c.doubanJade else c.gold,
                    fontSize = if (tabletLandscape) 14.sp else 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            } else if (meta.year.isEmpty()) {
                Text(" ", fontSize = if (tabletLandscape) 14.sp else 11.sp)
            }
        }
    }
}

/**
 * 原型 3：电影 / 动漫 / 厂牌纯净海报墙
 * - 竖屏：3 列（厂牌带品牌头幕）
 * - 横屏电影/动漫：自适应 6 列影院级全宽海报墙（1920x1080 一屏直览 12 部！）
 * - 横屏厂牌：走上方 LandscapeSplitPosterLayout 左品牌立柱 + 右 5 列海报库
 */
@Composable
private fun StudioCleanPosterGallery(
    gridState: LazyGridState,
    shelf: ShelfDef,
    studioBackdrop: String?,
    items: List<RecommendItem>,
    accent: Color,
    landscape: Boolean,
    horizontalPad: Dp,
    topClearance: Dp,
    bottomClearance: Dp,
    loadingMore: Boolean,
    playedEntrance: MutableSet<Int>,
    entranceMotion: ShelfEntranceMotion,
    motionFactor: Float,
    onLoadMore: suspend () -> Unit,
    onOpen: (RecommendItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val tabletLandscape = landscape && windowLayout().wide
        val cols = if (landscape) {
            posterColumns(
                available = (maxWidth - horizontalPad * 2).coerceAtLeast(520.dp),
                portrait = 3,
                cell = if (tabletLandscape) 132.dp else 118.dp,
            ).coerceIn(5, if (tabletLandscape) 6 else 7)
        } else {
            3
        }
        ShelfLoadMoreEffect(gridState, items.size, cols, onLoadMore)

        val showBrandBanner = shelf.style == ShelfStyle.STUDIO_PORTAL && !landscape

        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = topClearance,
                bottom = bottomClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (landscape) 13.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(if (landscape) 18.dp else 16.dp),
        ) {
            if (showBrandBanner) {
                item(key = "studio_banner", span = { GridItemSpan(cols) }) {
                    StudioBrandHeroBanner(
                        shelf = shelf,
                        backdropUrl = studioBackdrop ?: items.firstOrNull()?.heroArtUrl(),
                        accent = accent,
                    )
                }
            }
            itemsIndexed(items, key = { _, it -> "stp_${recommendItemKey(it)}" }) { idx, item ->
                ArchetypeStaggerEntrance(index = idx, entranceKey = shelf.key, entranceMotion = entranceMotion, cols = cols, played = playedEntrance, motionFactor = motionFactor) {
                    StudioPosterTile(item = item, onClick = { onOpen(item) })
                }
            }
            if (loadingMore) {
                item(span = { GridItemSpan(cols) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioBrandHeroBanner(
    shelf: ShelfDef,
    backdropUrl: String?,
    accent: Color,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(138.dp)
            .shadow(if (c.isDark) 8.dp else 12.dp, shape, ambientColor = accent.copy(alpha = 0.25f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(Color(0xFF13151F))
            .border(0.7.dp, accent.copy(alpha = 0.35f), shape),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModelFade(backdropUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.34f },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Color(0xEB10121B),
                        0.58f to Color(0x9E10121B),
                        1f to accent.copy(alpha = 0.28f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BrandLogo(
                shelf = shelf,
                modifier = Modifier.width(148.dp).height(34.dp),
                tint = Color.White,
            )
            Text(
                text = shelf.title,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (shelf.subtitle.isNotBlank()) {
                Text(
                    text = shelf.subtitle,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StudioPosterTile(item: RecommendItem, onClick: () -> Unit) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(12.dp)
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }
    val posterWidthPx = with(LocalDensity.current) { 128.dp.roundToPx() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(if (c.isDark) 6.dp else 9.dp, shape, spotColor = c.shadowSpot)
                .clip(shape)
                .background(c.surfaceAlt)
                .border(0.55.dp, c.hairline, shape),
        ) {
            AsyncImage(
                model = rememberPicModelFade(item.cardPosterUrl(posterWidthPx)),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(7.dp))
        GalleryTitle(item.title, if (tabletLandscape) 16.sp else 12.5.sp)
        Spacer(Modifier.height(2.dp))
        val sub = buildList {
            if (meta.year.isNotEmpty()) add(meta.year)
            if (score != null) add(String.format(Locale.US, "★ %.1f", score))
        }.joinToString(" · ")
        Text(
            text = sub.ifEmpty { " " },
            color = c.textMuted,
            fontSize = if (tabletLandscape) 14.sp else 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArchetypePrismBackdrop(
    archetype: ShelfArchetype,
    accent: Color,
    artUrl: String?,
    enterProgress: Float,
) {
    val c = Prism.colors
    if (c.wallpaper) return
    Box(Modifier.fillMaxSize()) {
        if (!artUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModelFade(artUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .graphicsLayer { alpha = (if (c.isDark) 0.20f else 0.10f) * enterProgress },
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                Brush.verticalGradient(
                    0f to c.canvas.copy(alpha = if (c.isDark) 0.55f else 0.78f),
                    0.32f to c.canvas.copy(alpha = 0.96f),
                    1f to c.canvas,
                ),
            )
            val glowAlpha = if (c.isDark) 0.30f else 0.14f
            when (archetype) {
                ShelfArchetype.STUDIO_PORTAL -> {
                    val r = w * (0.30f + 0.72f * enterProgress)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(accent.copy(alpha = glowAlpha * enterProgress), Color.Transparent),
                            Offset(w * 0.5f, h * 0.06f),
                            r,
                        ),
                        radius = r,
                        center = Offset(w * 0.5f, h * 0.06f),
                    )
                }
                ShelfArchetype.WIDESCREEN_GALLERY -> {
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = glowAlpha * 0.65f * enterProgress), Color.Transparent),
                            startX = 0f,
                            endX = w * 0.85f,
                        ),
                    )
                }
                ShelfArchetype.DOUBAN_GALLERY -> {
                    val r = w * 0.88f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(accent.copy(alpha = glowAlpha * 0.70f * enterProgress), Color.Transparent),
                            Offset(w * 0.84f, h * 0.08f),
                            r,
                        ),
                        radius = r,
                        center = Offset(w * 0.84f, h * 0.08f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CardDealPosterStack(
    items: List<RecommendItem>,
    accent: Color,
    landscape: Boolean,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cardWidth = if (landscape) 68.dp else 56.dp
    val cardHeight = if (landscape) 100.dp else 84.dp
    val posterWidthPx = with(LocalDensity.current) { cardWidth.roundToPx() }
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .size(width = cardWidth + 34.dp, height = cardHeight + 24.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = 0.96f + alpha * 0.04f
                scaleY = 0.96f + alpha * 0.04f
            },
    ) {
        items.forEachIndexed { index, item ->
            val middle = (items.lastIndex / 2f)
            val fan = index - middle
            val art = item.cardPosterUrl(posterWidthPx)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = cardWidth, height = cardHeight)
                    .offset(x = (fan * 13f).dp, y = (-fan * 8f).dp)
                    .graphicsLayer {
                        rotationZ = fan * 8f
                    }
                    .shadow(18.dp, shape, spotColor = accent.copy(alpha = 0.48f))
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.72f), Color(0xFF111827), Color(0xFF080B12))))
                    .border(1.dp, Color.White.copy(alpha = 0.72f), shape),
            ) {
                if (art.isNotBlank()) {
                    AsyncImage(
                        model = rememberPicModelFade(art),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.06f),
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.74f),
                        ),
                    ),
                )
                Box(
                    Modifier.align(Alignment.Center).size(17.dp).clip(CircleShape)
                        .background(accent.copy(alpha = 0.88f))
                        .border(1.dp, Color.White.copy(alpha = 0.84f), CircleShape),
                )
            }
        }
    }
}

@Composable
private fun ArchetypeStaggerEntrance(
    index: Int,
    entranceKey: String,
    entranceMotion: ShelfEntranceMotion,
    cols: Int,
    played: MutableSet<Int>,
    motionFactor: Float,
    content: @Composable () -> Unit,
) {
    // 只给首屏前 10 张牌编排入场，后续加载和滚动回收不重复播放。
    if (index >= 10 || index in played || motionFactor <= 0f) {
        content()
        return
    }
    val anim = remember(entranceKey, index, entranceMotion) { Animatable(0f) }
    var cardCenter by remember(entranceKey, index) { mutableStateOf<Offset?>(null) }
    val viewportSize = LocalWindowInfo.current.containerSize
    val viewportCenter = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
    LaunchedEffect(entranceKey, index, entranceMotion, motionFactor) {
        snapshotFlow { cardCenter }.filterNotNull().first()
        val row = index / cols.coerceAtLeast(1)
        val column = index % cols.coerceAtLeast(1)
        val stagger = when (entranceMotion) {
            ShelfEntranceMotion.CENTER_DEAL -> index * 28L
            ShelfEntranceMotion.SHUTTER_REVEAL -> row * 74L + (column % 2) * 18L
            ShelfEntranceMotion.ORBITAL -> index * 22L
            ShelfEntranceMotion.RISING -> row * 64L + column * 12L
            ShelfEntranceMotion.LIGHT_RAIL -> row * 72L + column * 16L
        }
        val delayMs = (stagger * motionFactor).toLong().coerceAtMost((260f * motionFactor).toLong())
        if (delayMs > 0) delay(delayMs)
        if (entranceMotion == ShelfEntranceMotion.CENTER_DEAL) {
            anim.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 360f / motionFactor))
        } else {
            anim.animateTo(1f, tween((620f * motionFactor).toInt().coerceAtLeast(1), easing = FastOutSlowInEasing))
        }
        played.add(index)
    }
    val row = index / cols
    val column = index % cols
    val direction = if (row % 2 == 0) -1f else 1f
    Box(
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                val origin = coordinates.positionInWindow()
                cardCenter = origin + Offset(coordinates.size.width / 2f, coordinates.size.height / 2f)
            }
            .graphicsLayer {
                val p = anim.value
                val remaining = 1f - p
                val target = cardCenter
                alpha = if (entranceMotion == ShelfEntranceMotion.CENTER_DEAL) p else (p * 4f).coerceIn(0f, 1f)
                when (entranceMotion) {
                    ShelfEntranceMotion.CENTER_DEAL -> {
                        val centerDelta = target?.let { viewportCenter - it } ?: Offset.Zero
                        translationX = centerDelta.x * remaining
                        translationY = centerDelta.y * remaining
                        scaleX = 0.62f + 0.38f * p
                        scaleY = 0.62f + 0.38f * p
                        rotationY = (if (index % 2 == 0) 1f else -1f) * 58f * remaining
                        rotationZ = (if (index % 2 == 0) -1f else 1f) * 6f * remaining
                        cameraDistance = 18f * density
                    }
                    ShelfEntranceMotion.SHUTTER_REVEAL -> {
                        val sign = if (column < cols / 2f) -1f else 1f
                        scaleX = 1f + 0.16f * remaining
                        scaleY = scaleX
                        rotationY = sign * 32f * remaining
                        cameraDistance = size.width * 3f
                    }
                    ShelfEntranceMotion.ORBITAL -> {
                        val centerDelta = target?.let { viewportCenter - it } ?: Offset.Zero
                        val angle = index * 2.4f + remaining * 3.8f
                        val radius = minOf(viewportSize.width, viewportSize.height) * 0.24f * sin(p * 3.1415927f)
                        translationX = centerDelta.x * remaining + cos(angle) * radius
                        translationY = centerDelta.y * remaining + sin(angle) * radius
                        scaleX = 0.24f + 0.76f * p
                        scaleY = scaleX
                        rotationZ = -65f * remaining
                    }
                    ShelfEntranceMotion.RISING -> {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        val lift = sin(p * 3.1415927f)
                        translationY = size.height * (0.55f * remaining - 0.25f * lift)
                        rotationX = -88f * remaining + 38f * lift
                        rotationZ = (column - (cols - 1) / 2f) * remaining * 7f
                        cameraDistance = size.height * 3f
                    }
                    ShelfEntranceMotion.LIGHT_RAIL -> {
                        translationX = direction * size.width * 0.86f * remaining
                        rotationY = -direction * 48f * remaining
                        rotationZ = direction * 9f * remaining
                        cameraDistance = size.width * 3f
                    }
                }
            }
            .drawWithCache {
                val shutter = Path()
                onDrawWithContent {
                    val progress = anim.value
                    if (progress >= 1f) {
                        drawContent()
                    } else if (entranceMotion == ShelfEntranceMotion.SHUTTER_REVEAL) {
                        shutter.reset()
                        val strip = size.height / 7f
                        repeat(7) { blade ->
                            val reveal = (progress * 1.6f - blade * 0.1f).coerceIn(0f, 1f)
                            val top = blade * strip
                            val left = if (blade % 2 == 0) 0f else size.width * (1f - reveal)
                            shutter.addRect(Rect(left, top, left + size.width * reveal, top + strip + 1f))
                        }
                        clipPath(shutter) { this@onDrawWithContent.drawContent() }
                    } else {
                        drawContent()
                        if (entranceMotion == ShelfEntranceMotion.LIGHT_RAIL) {
                            val center = size.width * (0.5f + direction * (progress - 0.5f) * 2f)
                            val band = size.width * 0.32f
                            drawRect(Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.48f), Color.Transparent),
                                Offset(center - band, size.height * 0.45f),
                                Offset(center + band, size.height * 0.55f),
                            ))
                        }
                    }
                }
            },
    ) {
        content()
    }
}

@Composable
private fun ArchetypeLoadingSkeleton(
    archetype: ShelfArchetype,
    landscape: Boolean,
    horizontalPad: Dp,
    topClearance: Dp,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .tabContentPadding()
            .padding(start = horizontalPad, end = horizontalPad, top = topClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (archetype) {
            ShelfArchetype.WIDESCREEN_GALLERY -> {
                if (landscape) {
                    PrismShimmer(Modifier.fillMaxWidth().height(208.dp), RoundedCornerShape(20.dp))
                } else {
                    PrismShimmer(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(18.dp))
                }
                val cols = if (landscape) 3 else 2
                repeat(2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(cols) {
                            PrismShimmer(Modifier.weight(1f).aspectRatio(16f / 9f), RoundedCornerShape(13.dp))
                        }
                    }
                }
            }
            else -> {
                val cols = if (landscape) 6 else 3
                repeat(3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        repeat(cols) {
                            PrismShimmer(Modifier.weight(1f).aspectRatio(2f / 3f), RoundedCornerShape(12.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Observe both visible position and item count, so a still-near-end grid loads subsequent pages. */
@Composable
private fun ShelfLoadMoreEffect(
    state: LazyGridState,
    itemCount: Int,
    columns: Int,
    onLoadMore: suspend () -> Unit,
) {
    val count by rememberUpdatedState(itemCount)
    val cols by rememberUpdatedState(columns)
    val load by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state) {
        snapshotFlow {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            count to (count > 0 && last >= count - cols * 2)
        }.collect { (_, nearEnd) -> if (nearEnd) load() }
    }
}
