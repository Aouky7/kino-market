package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val HERO_AUTO_MS = 6000L

/**
 * 竖屏宽幕轮播：整页等宽，固定对称内边距，不露邻页、不随滑动缩放。
 * 16:10 画幅只保留克制的小尺寸字标与单行元信息，简介留给详情页。
 * Logo 固定高度且同时限制宽度，避免横字标、竖字标改变卡片视觉重心。
 */
@Composable
internal fun EmbyPortraitHero(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    atmosphere: PrismAtmosphere,
    horizontalPad: Dp,
    onSelect: (Int) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val c = Prism.colors
    val cardShape = RoundedCornerShape(22.dp)

    if (items.isEmpty()) {
        if (loading) {
            PrismShimmer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .aspectRatio(1.5f),
                shape = cardShape,
            )
        }
        return
    }

    val pager = rememberPagerState(
        initialPage = index.coerceIn(0, items.lastIndex),
        pageCount = { items.size },
    )
    val scope = rememberCoroutineScope()
    val isDragged by pager.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            if (settled in items.indices) onSelect(settled)
        }
    }

    LaunchedEffect(pager.settledPage, isDragged, items.size) {
        if (items.size <= 1 || isDragged) return@LaunchedEffect
        delay(HERO_AUTO_MS)
        val next = (pager.settledPage + 1) % items.size
        pager.animateScrollToPage(next, animationSpec = tween(520))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalPager(
            state = pager,
            // Each full-width page owns the same inset. First/middle/last pages share
            // identical bounds, with no contentPadding/edge-peek asymmetry.
            contentPadding = PaddingValues(0.dp),
            pageSpacing = 0.dp,
            beyondViewportPageCount = 1,
            key = { items[it].id },
            modifier = Modifier.fillMaxWidth().clipToBounds(),
        ) { page ->
            val slide = items[page]
            val meta = remember(slide.id) { parseItemMeta(slide) }
            val score = slide.doubanRating?.takeIf { it > 0 } ?: slide.rating?.takeIf { it > 0 }
            val isDouban = slide.doubanRating != null && slide.doubanRating > 0

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .aspectRatio(1.5f)
                    .shadow(
                        elevation = if (c.isDark) 12.dp else 16.dp,
                        shape = cardShape,
                        ambientColor = atmosphere.primaryGlow.copy(alpha = if (c.isDark) 0.25f else 0.30f),
                        spotColor = c.shadowSpot,
                    )
                    .clip(cardShape)
                    .background(Color(0xFF14161F))
                    .border(0.65.dp, Color.White.copy(alpha = if (c.isDark) 0.16f else 0.28f), cardShape)
                    .clickable { onOpen(slide) },
            ) {
                // 16:9 原生无字高清剧照（黄金比例，零人脸过度放大裁切）
                AsyncImage(
                    model = rememberPicModelFade(slide.heroArtUrl()),
                    contentDescription = slide.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )

                // 渐变集中在底部信息区域，主体画面不再因简介而大面积压暗。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.50f to Color.Transparent,
                                0.78f to Color(0x760A0C12),
                                1f to Color(0xD90A0C12),
                            ),
                        ),
                )

                // 固定左下基线：小字标 + 评分/年份/类型，不叠简介。
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    EmbyHeroLogoOrTitle(item = slide, landscape = false)

                    Spacer(Modifier.height(8.dp))

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (score != null) {
                            if (isDouban) {
                                Text(
                                    text = String.format(Locale.US, "豆瓣 %.1f", score),
                                    color = Color(0xFF42D185),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else {
                                Icon(Icons.Rounded.Star, null, tint = Color(0xFFF5BD55), modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f", score),
                                    color = Color(0xFFF5BD55),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        val rest = listOfNotNull(
                            meta.year.takeIf { it.isNotEmpty() },
                            meta.genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
                        ).joinToString("  ·  ")
                        if (rest.isNotEmpty()) {
                            if (score != null) Text("  ·  ", color = Color.White.copy(alpha = 0.48f), fontSize = 11.5.sp)
                            Text(
                                text = rest,
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // 置于干净浅/深画布上的极简胶囊指示点
        EmbyDotIndicators(
            portrait = true,
            count = items.size,
            activeIndex = pager.currentPage,
            onSelect = { target -> scope.launch { pager.animateScrollToPage(target, animationSpec = tween(420)) } },
        )
    }
}

/**
 * 横屏宽幕沉浸画廊轮播（Apple TV+ / Infuse Theater 级宽屏范式）：
 * - 彻底摒弃旧版「左侧死黑拼接块 + 右下缩略图挡画面」设计
 * - 两张并列海报按单张宽度逐项滑动：右卡平移到左位，下一张从右侧补入
 * - 仅在左下文字落点铺设柔和暗羽化保护官方透明 PNG Logo 与元信息，右侧与上半画面 100% 通透明亮
 * - 拖拽即时暂停自动轮播，底部居中极简胶囊指示点，浅/深双主题通透协调
 */
@Composable
internal fun EmbyLandscapeHero(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    atmosphere: PrismAtmosphere,
    horizontalPad: Dp,
    onSelect: (Int) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val screenH = configuration.screenHeightDp
    val tabletLandscape = configuration.screenWidthDp >= 600 && configuration.screenWidthDp > configuration.screenHeightDp
    val stageH = (screenH * 0.44f).coerceIn(200f, 286f).dp
    val cardShape = RoundedCornerShape(20.dp)

    if (items.isEmpty()) {
        if (loading) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(2) { PrismShimmer(Modifier.weight(1f).height(stageH), cardShape) }
            }
        }
        return
    }

    val loopItems = remember(items) { if (items.size > 1) items + items.take(2) else items }
    val railState = rememberLazyListState(initialFirstVisibleItemIndex = index.coerceIn(0, items.lastIndex))
    val snap = rememberSnapFlingBehavior(railState, snapPosition = SnapPosition.Start)
    var settledIndex by remember(items) { mutableIntStateOf(index.coerceIn(0, items.lastIndex)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(railState, items.size) {
        snapshotFlow { railState.firstVisibleItemIndex to railState.isScrollInProgress }
            .collect { (firstIndex, scrolling) ->
                if (!scrolling) {
                    if (firstIndex >= items.size) {
                        railState.scrollToItem(0)
                        settledIndex = 0
                        onSelect(0)
                    } else {
                        settledIndex = firstIndex.coerceIn(0, items.lastIndex)
                        onSelect(settledIndex)
                    }
                }
            }
    }

    LaunchedEffect(index, items.size) {
        val target = index.coerceIn(0, items.lastIndex)
        if (!railState.isScrollInProgress && railState.firstVisibleItemIndex != target) {
            railState.scrollToItem(target)
        }
    }

    LaunchedEffect(settledIndex, railState.isScrollInProgress, items.size) {
        if (items.size <= 1 || railState.isScrollInProgress) return@LaunchedEffect
        delay(HERO_AUTO_MS)
        val next = (settledIndex + 1).coerceAtMost(items.size)
        railState.animateScrollToItem(next)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = ((maxWidth - horizontalPad * 2 - 14.dp) / 2).coerceAtLeast(100.dp)
            LazyRow(
                state = railState,
                flingBehavior = snap,
                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPad).clipToBounds(),
                contentPadding = PaddingValues(0.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(
                    items = loopItems,
                    key = { itemIndex, item -> if (itemIndex < items.size) item.id else "hero_loop_" + itemIndex + "_" + item.id },
                ) { _, item ->
                    LandscapeHeroTile(
                        item = item,
                        height = stageH,
                        width = cardWidth,
                        atmosphere = atmosphere,
                        tabletLandscape = tabletLandscape,
                        onClick = { onOpen(item) },
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        EmbyDotIndicators(
            count = items.size,
            activeIndex = settledIndex,
            onSelect = { target -> scope.launch { railState.animateScrollToItem(target) } },
        )
    }
}

@Composable
private fun LandscapeHeroTile(
    item: RecommendItem,
    height: Dp,
    width: Dp,
    atmosphere: PrismAtmosphere,
    tabletLandscape: Boolean,
    onClick: () -> Unit,
) {
    val c = Prism.colors
    val cardShape = RoundedCornerShape(20.dp)
    val meta = remember(item.id) { parseItemMeta(item) }
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }
    val isDouban = item.doubanRating != null && item.doubanRating > 0

    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .shadow(
                elevation = if (c.isDark) 11.dp else 16.dp,
                shape = cardShape,
                ambientColor = atmosphere.primaryGlow.copy(alpha = if (c.isDark) 0.22f else 0.26f),
                spotColor = c.shadowSpot,
            )
            .clip(cardShape)
            .background(Color(0xFF12151E))
            .border(0.7.dp, Color.White.copy(alpha = if (c.isDark) 0.16f else 0.32f), cardShape)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = rememberPicModelFade(item.heroArtUrl()),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.50f to Color.Transparent,
                    0.78f to Color(0x94080A12),
                    1f to Color(0xD8080A12),
                ),
            ).background(
                Brush.horizontalGradient(
                    0f to Color(0x52080A12),
                    0.40f to Color.Transparent,
                ),
            ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.82f)
                .padding(start = 18.dp, end = 12.dp, bottom = 15.dp),
        ) {
            EmbyHeroLogoOrTitle(item = item, landscape = true)
            val line = listOfNotNull(
                score?.let { if (isDouban) "豆瓣 " + String.format(Locale.US, "%.1f", it) else "★ " + String.format(Locale.US, "%.1f", it) },
                meta.year.takeIf { it.isNotEmpty() },
                meta.genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
            ).joinToString("  ·  ")
            if (line.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = line,
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = if (tabletLandscape) 12.5.sp else 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
@Composable
private fun EmbyHeroLogoOrTitle(item: RecommendItem, landscape: Boolean) {
    val logo = item.fullLogoPath
    var logoFailed by remember(item.id, logo) { mutableStateOf(false) }
    if (logo.isNotEmpty() && !logoFailed) {
        AsyncImage(
            model = rememberPicModelFade(logo),
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { logoFailed = true },
            modifier = if (landscape) {
                Modifier.fillMaxWidth(0.54f).heightIn(max = 38.dp)
            } else {
                // Constrain both axes, not only height: wide wordmarks must stay small too.
                Modifier.fillMaxWidth(0.46f).height(34.dp)
            },
        )
    } else {
        Text(
            text = item.title,
            color = Color.White,
            fontSize = if (landscape) 21.sp else 19.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.70f),
                    offset = Offset(0f, 2f),
                    blurRadius = 10f,
                ),
            ),
        )
    }
}

@Composable
private fun EmbyDotIndicators(
    count: Int,
    activeIndex: Int,
    portrait: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val c = Prism.colors
    if (count <= 1) return
    val activeColor = c.textPrimary
    val idleColor = c.textPrimary.copy(alpha = 0.20f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (portrait) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val active = i == activeIndex
            val w by animateDpAsState(if (active) 18.dp else 5.dp, spring(0.76f, 440f), label = "embyDot")
            Box(
                modifier = Modifier
                    .clickable { onSelect(i) }
                    .padding(horizontal = if (portrait) 3.dp else 0.dp, vertical = if (portrait) 6.dp else 0.dp)
                    .height(4.dp)
                    .width(w)
                    .clip(CircleShape)
                    .background(if (active) activeColor else idleColor),
            )
        }
    }
}
