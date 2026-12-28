package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import com.github.tvbox.osc.mobile.R
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.EntryDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ShelfDef
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbArtwork
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme
import com.github.tvbox.osc.mobile.ui.theme.isDark
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.Locale

/**
 * 原生双主题自适应影院画廊设计系统（跟随 Koreplay 浅色 / 深色主题）：
 * - 浅色模式：通透瓷白画廊底色 + 主视觉淡彩氛围晕染 + 柔和画廊投影 + 与 Koreplay 浅色液态玻璃底栏无缝统一
 * - 深色模式：黑曜石深影院底色 + 动态氛围微光 + 锐利暗色层次
 * - 全局零丑陋角标贴纸，让 TMDB 官方透明 PNG Logo 与原生高清剧照/海报成为主角
 */
@Immutable
internal data class PrismColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val gold: Color,
    val doubanJade: Color,
    val shadowSpot: Color,
    val wallpaper: Boolean = false,
)

internal val LocalPrismColors = compositionLocalOf {
    PrismColors(
        isDark = false,
        canvas = Color(0xFFF6F7FA),
        surface = Color(0xFFFFFFFF),
        surfaceAlt = Color(0xFFECEEF3),
        hairline = Color(0x14000000),
        textPrimary = Color(0xFF14161D),
        textSecondary = Color(0xFF5D6373),
        textMuted = Color(0xFF8B91A1),
        gold = Color(0xFFD9901A),
        doubanJade = Color(0xFF1E9E57),
        shadowSpot = Color(0x2E0F172A),
    )
}

internal object Prism {
    val DisplayFont = FontFamily(
        Font(R.font.style2_inter_400, FontWeight.Normal),
        Font(R.font.style2_inter_500, FontWeight.Medium),
        Font(R.font.style2_inter_600, FontWeight.SemiBold),
        Font(R.font.style2_inter_700, FontWeight.Bold),
        Font(R.font.style2_inter_800, FontWeight.ExtraBold),
    )

    val colors: PrismColors
        @Composable get() = LocalPrismColors.current
}

@Composable
internal fun PrismThemeScope(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val wallpaper = LocalWallpaperBaseScheme.current != null
    val portraitWallpaper = wallpaper && !windowLayout().landscape
    val dark = if (wallpaper) scheme.onSurface.luminance() > 0.5f else LocalThemeConfig.current.isDark()
    val palette = remember(wallpaper, portraitWallpaper, dark, scheme) {
        val base = if (dark) {
            PrismColors(
                isDark = true,
                canvas = scheme.background,
                surface = Color(0xFF171922),
                surfaceAlt = Color(0xFF212432),
                hairline = Color(0x1AFFFFFF),
                textPrimary = Color(0xFFF5F6F9),
                textSecondary = Color(0xFF9EA4B2),
                textMuted = Color(0xFF6B7180),
                gold = Color(0xFFF5BD55),
                doubanJade = Color(0xFF42D185),
                shadowSpot = Color(0xAA000000),
            )
        } else {
            PrismColors(
                isDark = false,
                canvas = scheme.background,
                surface = scheme.surface,
                surfaceAlt = Color(0xFFEDF0F5),
                hairline = Color(0x140E1320),
                textPrimary = Color(0xFF14161E),
                textSecondary = Color(0xFF5B6272),
                textMuted = Color(0xFF8A91A2),
                gold = Color(0xFFD68B16),
                doubanJade = Color(0xFF1B9E55),
                shadowSpot = Color(0x29101828),
            )
        }
        if (!wallpaper) return@remember base
        val backing = if (dark) Color(0xFF10131C) else Color(0xFFF7F8FC)
        base.copy(
            wallpaper = true,
            canvas = backing.copy(alpha = when {
                portraitWallpaper && dark -> 0.63f
                portraitWallpaper -> 0.65f
                dark -> 0.38f
                else -> 0.56f
            }),
            surface = backing.copy(alpha = 0.68f),
            surfaceAlt = base.surfaceAlt.copy(alpha = 0.78f),
            hairline = scheme.outlineVariant,
            textPrimary = scheme.onSurface,
            textSecondary = scheme.onSurface.copy(alpha = 0.88f),
            textMuted = scheme.onSurface.copy(alpha = if (portraitWallpaper) 0.84f else 0.76f),
            gold = if (portraitWallpaper && !dark) Color(0xFF764000) else base.gold,
            doubanJade = if (portraitWallpaper && !dark) Color(0xFF005132) else base.doubanJade,
        )
    }
    val baseText = LocalTextStyle.current
    CompositionLocalProvider(
        LocalPrismColors provides palette,
        LocalTextStyle provides baseText.copy(fontFamily = Prism.DisplayFont),
        content = content,
    )
}

@Immutable
internal data class PrismAtmosphere(
    val deepCanvas: Color,
    val primaryGlow: Color,
    val secondaryGlow: Color,
)

@Composable
internal fun rememberPrismAtmosphere(artUrl: String?): PrismAtmosphere {
    val c = Prism.colors
    val ctx = LocalContext.current
    var rawPrimary by remember { mutableStateOf(Color(0xFF3B66D6)) }
    var rawSecondary by remember { mutableStateOf(Color(0xFF7B5AC8)) }

    LaunchedEffect(artUrl) {
        if (artUrl.isNullOrBlank()) return@LaunchedEffect
        val sample = runCatching { TmdbArtwork.colorSample(ctx, artUrl) }.getOrNull() ?: return@LaunchedEffect
        val list = sample.palette
        rawPrimary = list.firstOrNull() ?: Color(0xFF3B66D6)
        rawSecondary = list.getOrNull(1) ?: list.firstOrNull() ?: Color(0xFF7B5AC8)
    }

    val targetCanvas = if (c.isDark) lerp(c.canvas, rawPrimary, 0.16f) else lerp(c.canvas, rawPrimary, 0.04f)
    val canvas by animateColorAsState(targetCanvas, tween(750), label = "eCanvas")
    val g1 by animateColorAsState(rawPrimary, tween(750), label = "eGlow1")
    val g2 by animateColorAsState(rawSecondary, tween(750), label = "eGlow2")
    return PrismAtmosphere(deepCanvas = canvas, primaryGlow = g1, secondaryGlow = g2)
}

/** 浅/深自适应画廊氛围幕：浅色模式呈现干净瓷白与极轻主视觉淡彩水彩晕染；深色模式呈现柔和暗影院光晕 */
@Composable
internal fun EmbyAmbientBackdrop(atmosphere: PrismAtmosphere, modifier: Modifier = Modifier) {
    val c = Prism.colors
    if (c.wallpaper) return
    Canvas(modifier.fillMaxSize()) {
        drawRect(
            Brush.verticalGradient(
                0f to atmosphere.deepCanvas,
                0.55f to c.canvas,
                1f to c.canvas,
            ),
        )
        val orbAlpha = if (c.isDark) 0.14f else 0.10f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(atmosphere.primaryGlow.copy(alpha = orbAlpha), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.22f),
                radius = size.width * 0.95f,
            ),
            radius = size.width * 0.95f,
            center = Offset(size.width * 0.5f, size.height * 0.22f),
        )
    }
}

internal fun Modifier.prismPressScale(pressedScale: Float = 0.968f): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 540f),
        label = "embyPress",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

internal fun Modifier.prismBorder(
    shape: Shape,
    accent: Color = Color.White,
    width: Dp = 0.65.dp,
): Modifier = composed {
    val c = Prism.colors
    val start = if (c.isDark) Color.White.copy(alpha = 0.24f) else accent.copy(alpha = 0.20f)
    val mid = accent.copy(alpha = if (c.isDark) 0.14f else 0.12f)
    val end = if (c.isDark) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.06f)
    this.border(
        width = width,
        brush = Brush.linearGradient(0f to start, 0.55f to mid, 1f to end),
        shape = shape,
    )
}

/** 浮层磨砂玻璃圆钮（在浅色背景上自动切换亮色磨砂，在深色/Hero上呈现暗色磨砂） */
@Composable
internal fun PrismGlassCircleButton(
    hazeState: HazeState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    onMediaOverlay: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = Prism.colors
    val darkSurface = onMediaOverlay || c.isDark
    val tint = if (darkSurface) Color(0x5210121A) else Color(0xB8FFFFFF)
    val fallbackBg = if (darkSurface) Color(0x7A12141E) else Color(0xE8FFFFFF)
    val borderColor = if (darkSurface) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.08f)

    val bgMod = if (hazeState != null && Build.VERSION.SDK_INT >= 31) {
        Modifier.hazeBlur(
            input = HazeInput.Backdrop(hazeState),
            style = HazeBlurStyle {
                blurRadius(18.dp)
                colorEffects(listOf(HazeColorEffect.tint(tint)))
            },
        )
    } else {
        Modifier.background(fallbackBg)
    }
    Box(
        modifier = modifier
            .size(size)
            .shadow(if (darkSurface) 0.dp else 6.dp, CircleShape, spotColor = c.shadowSpot)
            .clip(CircleShape)
            .then(bgMod)
            .border(0.65.dp, borderColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** 极简画廊分区头 */
@Composable
internal fun EmbySectionHeader(
    title: String,
    subtitle: String? = null,
    horizontalPad: Dp,
    onMore: (() -> Unit)? = null,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = c.textPrimary,
                fontSize = if (tabletLandscape) 22.sp else 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.25).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = c.textMuted,
                    fontSize = if (tabletLandscape) 13.sp else 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onMore != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onMore)
                    .padding(horizontal = 6.dp, vertical = if (windowLayout().landscape) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "全部",
                    color = c.textSecondary,
                    fontSize = if (tabletLandscape) 14.sp else 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = c.textSecondary,
                    modifier = Modifier.size(if (tabletLandscape) 18.dp else 16.dp),
                )
            }
        }
    }
}

/** Emby 招牌宽幕卡：16:9 无字高清 TMDB 剧照 + 官方透明 PNG Logo（零角标贴纸！） */
@Composable
internal fun EmbyLogoBackdropCard(
    item: RecommendItem,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(16.dp)
    val art = item.heroArtUrl()
    val logo = item.fullLogoPath
    var logoFailed by remember(item.id, logo) { mutableStateOf(false) }
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Column(
        modifier = modifier
            .width(width)
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(if (c.isDark) 10.dp else 12.dp, shape, ambientColor = c.shadowSpot, spotColor = c.shadowSpot)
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
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.44f to Color.Transparent,
                            1f to Color(0xCC0A0B10),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.72f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (logo.isNotEmpty() && !logoFailed) {
                    AsyncImage(
                        model = rememberPicModelFade(logo),
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        onError = { logoFailed = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (tabletLandscape) 42.dp else 38.dp),
                    )
                } else if (windowLayout().landscape) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.title,
                color = c.textPrimary,
                fontSize = if (tabletLandscape) 15.5.sp else 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val rightMeta = buildList {
                if (meta.year.isNotEmpty()) add(meta.year)
                if (score != null) add(String.format(Locale.US, "★ %.1f", score))
            }.joinToString(" · ")
            if (rightMeta.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = rightMeta,
                    color = c.textSecondary,
                    fontSize = if (tabletLandscape) 13.sp else 11.5.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

private val tmdbPosterFile = Regex("""/[A-Za-z0-9_-]+\.(?:jpe?g|png|webp)""", RegexOption.IGNORE_CASE)

private fun RecommendItem.cardPosterUrl(widthPx: Int): String {
    if (posterPath.isBlank()) return if (backdropPath.isBlank()) "" else fullBackdropPath
    // 只给 TMDB 原始文件名选档，直链、带签名或请求头的地址沿用原有解析。
    if ((tmdbId ?: 0) <= 0 || !tmdbPosterFile.matches(posterPath)) return fullPosterPath
    val size = when {
        widthPx <= 380 -> "w342"
        widthPx <= 500 -> "w500"
        else -> "w780"
    }
    return TmdbApi.getImageUrl(posterPath, size)
}

@Composable
private fun RecommendPoster(
    item: RecommendItem,
    modifier: Modifier,
    contentDescription: String? = item.title,
    placeholderAlignment: Alignment = Alignment.Center,
) {
    // 宽度和可见性属于布局节点；同位置换图时不一定再次收到布局回调。
    var widthPx by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onSizeChanged { widthPx = it.width }
            .onVisibilityChanged(minFractionVisible = 0.01f) { visible = it },
        contentAlignment = placeholderAlignment,
    ) {
        if (!visible || widthPx <= 0) return@Box
        val url = remember(item, widthPx) { item.cardPosterUrl(widthPx) }
        val model = rememberPicModelFade(url, crossfadeMs = 0)
        var failed by remember(url) { mutableStateOf(false) }
        var retry by remember(url) { mutableStateOf(false) }
        when {
            model == null -> Icon(Icons.Rounded.Movie, null, tint = Prism.colors.textMuted)
            failed -> IconButton(onClick = { retry = true; failed = false }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, "重新加载《${item.title}》海报", tint = Prism.colors.textSecondary)
            }
            else -> AsyncImage(
                model = remember(model, retry) {
                    if (retry) model.newBuilder().diskCachePolicy(CachePolicy.WRITE_ONLY).build() else model
                },
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 纯净 2:3 电影海报卡：画面零贴纸，浅色下像画廊挂画一样带柔和投影 */
@Composable
internal fun EmbyPurePosterCard(
    item: RecommendItem,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(13.dp)
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Column(
        modifier = modifier
            .width(width)
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        RecommendPoster(
            item = item,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(if (c.isDark) 8.dp else 10.dp, shape, ambientColor = c.shadowSpot, spotColor = c.shadowSpot)
                .clip(shape)
                .background(c.surfaceAlt)
                .border(0.55.dp, c.hairline, shape),
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.title,
            color = c.textPrimary,
            fontSize = if (tabletLandscape) 15.5.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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

/** 纯净 16:9 剧情剧照卡（零角标贴纸） */
@Composable
internal fun EmbyStoryStillCard(
    item: RecommendItem,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(14.dp)
    val art = item.fullBackdropPath.ifEmpty { item.fullPosterPath }
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }
    val isDouban = item.doubanRating != null && item.doubanRating > 0

    Column(
        modifier = modifier
            .width(width)
            .prismPressScale()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(if (c.isDark) 6.dp else 10.dp, shape, ambientColor = c.shadowSpot, spotColor = c.shadowSpot)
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
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.title,
                color = c.textPrimary,
                fontSize = if (tabletLandscape) 15.5.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (score != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isDouban) String.format(Locale.US, "豆瓣 %.1f", score) else String.format(Locale.US, "★ %.1f", score),
                    color = if (isDouban) c.doubanJade else c.gold,
                    fontSize = if (tabletLandscape) 13.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        val summary = item.description?.trim()?.takeIf { it.isNotBlank() } ?: meta.cardLine().ifEmpty { meta.heroLine() }
        Spacer(Modifier.height(3.dp))
        Text(
            text = summary.ifEmpty { " " },
            color = c.textSecondary,
            fontSize = if (tabletLandscape) 13.sp else 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 原创 3 海报扇形立体典藏片单卡（浅色下为淡彩瓷白画廊展台，深色下为极光暗玻璃展台）
 */
@Composable
internal fun FanSpreadDeckCard(
    shelf: ShelfDef,
    items: List<RecommendItem>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val accent = Color(shelf.accent)
    val shape = RoundedCornerShape(20.dp)
    val top3 = items.take(3)
    val miniWidth = if (tabletLandscape) 82.dp else 72.dp
    val miniHeight = if (tabletLandscape) 118.dp else 104.dp

    val bgBrush = if (c.isDark) {
        val tintBg = lerp(Color(0xFF151722), accent, 0.13f)
        Brush.verticalGradient(0f to tintBg, 0.58f to Color(0xFF13151F), 1f to Color(0xFF0F111A))
    } else {
        val softTop = lerp(Color.White, accent, 0.11f)
        Brush.verticalGradient(0f to softTop, 0.62f to Color.White, 1f to Color(0xFFFAFBFD))
    }

    Box(
        modifier = modifier
            .width(if (tabletLandscape) 224.dp else 204.dp)
            .height(if (tabletLandscape) 236.dp else 216.dp)
            .prismPressScale()
            .shadow(if (c.isDark) 6.dp else 12.dp, shape, ambientColor = accent.copy(alpha = 0.18f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(bgBrush)
            .prismBorder(shape, accent, 0.75.dp)
            .clickable(onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (c.isDark) 0.24f else 0.14f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.28f),
                    radius = size.width * 0.62f,
                ),
                radius = size.width * 0.62f,
                center = Offset(size.width * 0.5f, size.height * 0.28f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = if (tabletLandscape) 16.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (tabletLandscape) 126.dp else 114.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (top3.size >= 2) {
                    FanMiniPoster(
                        item = top3[1],
                        placeholderAlignment = Alignment.CenterStart,
                        width = miniWidth,
                        height = miniHeight,
                        modifier = Modifier
                            .offset(x = if (tabletLandscape) (-46).dp else (-40).dp, y = 8.dp)
                            .graphicsLayer {
                                rotationZ = -10f
                                scaleX = 0.84f
                                scaleY = 0.84f
                                alpha = if (c.isDark) 0.78f else 0.90f
                            },
                    )
                }
                if (top3.size >= 3) {
                    FanMiniPoster(
                        item = top3[2],
                        placeholderAlignment = Alignment.CenterEnd,
                        width = miniWidth,
                        height = miniHeight,
                        modifier = Modifier
                            .offset(x = if (tabletLandscape) 46.dp else 40.dp, y = 8.dp)
                            .graphicsLayer {
                                rotationZ = 10f
                                scaleX = 0.84f
                                scaleY = 0.84f
                                alpha = if (c.isDark) 0.78f else 0.90f
                            },
                    )
                }
                if (top3.isNotEmpty()) {
                    FanMiniPoster(
                        item = top3[0],
                        width = miniWidth,
                        height = miniHeight,
                        elevated = true,
                        accent = accent,
                    )
                } else {
                    PrismShimmer(Modifier.width(miniWidth).height(miniHeight), RoundedCornerShape(10.dp))
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = shelf.title,
                    color = c.textPrimary,
                    fontSize = if (tabletLandscape) 17.sp else 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                val leader = top3.firstOrNull()
                val leaderScore = leader?.let { it.doubanRating?.takeIf { s -> s > 0 } ?: it.rating?.takeIf { s -> s > 0 } }
                val leaderLine = if (leader != null) {
                    if (leaderScore != null) String.format(Locale.US, "%s · %.1f分", leader.title, leaderScore)
                    else leader.title
                } else {
                    shelf.subtitle
                }
                Text(
                    text = leaderLine,
                    color = c.textSecondary,
                    fontSize = if (tabletLandscape) 13.sp else 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FanMiniPoster(
    item: RecommendItem,
    width: Dp = 72.dp,
    height: Dp = 104.dp,
    modifier: Modifier = Modifier,
    placeholderAlignment: Alignment = Alignment.Center,
    elevated: Boolean = false,
    accent: Color = Color.White,
) {
    val c = Prism.colors
    val shape = RoundedCornerShape(10.dp)
    RecommendPoster(
        item = item,
        contentDescription = null,
        placeholderAlignment = placeholderAlignment,
        modifier = modifier
            .width(width)
            .height(height)
            .shadow(if (elevated) 14.dp else 6.dp, shape, ambientColor = accent.copy(alpha = 0.25f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(c.surfaceAlt)
            .border(
                if (elevated) 1.dp else 0.5.dp,
                if (elevated) Color.White.copy(alpha = if (c.isDark) 0.40f else 0.90f) else c.hairline,
                shape,
            ),
    )
}

/** 流媒体品牌卡（本身采用品牌深色电影质感，在浅色瓷白画廊上形成高级视觉锚点） */
@Composable
internal fun PrismStudioTile(
    entry: EntryDef,
    backdropUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val accent = Color(entry.accent)
    val tint = Color(entry.surfaceTint)
    val shape = RoundedCornerShape(15.dp)

    Box(
        modifier = modifier
            .width(if (tabletLandscape) 180.dp else 156.dp)
            .height(if (tabletLandscape) 96.dp else 84.dp)
            .prismPressScale()
            .shadow(if (c.isDark) 6.dp else 10.dp, shape, ambientColor = accent.copy(alpha = 0.24f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(tint)
            .border(0.7.dp, accent.copy(alpha = 0.34f), shape)
            .clickable(onClick = onClick),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModelFade(backdropUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.30f },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to tint.copy(alpha = 0.92f),
                        0.62f to tint.copy(alpha = 0.52f),
                        1f to accent.copy(alpha = 0.26f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.name,
                color = Color.White,
                fontSize = if (tabletLandscape) 19.sp else 17.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
            )
            Text(
                text = entry.subtitle,
                color = Color.White.copy(alpha = 0.68f),
                fontSize = if (tabletLandscape) 12.5.sp else 11.sp,
                maxLines = 1,
            )
        }
    }
}

/**
 * 影业与动画厂牌专属影院卡（漫威 / DC / 皮克斯 / 吉卜力 / A24 / 京都动画 / MAPPA / 飞碟社）：
 * 全幅代表作高清剧照 + 左侧品牌色光柱 + 英文厂牌眉标 + 醒目中文厂牌名，与流媒体卡形成清晰视觉层次。
 */
@Composable
internal fun CompanyUniverseCard(
    entry: EntryDef,
    backdropUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val tabletLandscape = windowLayout().let { it.landscape && it.wide }
    val accent = Color(entry.accent)
    val tint = Color(entry.surfaceTint)
    val shape = RoundedCornerShape(17.dp)

    Box(
        modifier = modifier
            .width(if (tabletLandscape) 212.dp else 184.dp)
            .height(if (tabletLandscape) 116.dp else 102.dp)
            .prismPressScale()
            .shadow(if (c.isDark) 8.dp else 12.dp, shape, ambientColor = accent.copy(alpha = 0.28f), spotColor = c.shadowSpot)
            .clip(shape)
            .background(tint)
            .border(0.75.dp, accent.copy(alpha = 0.38f), shape)
            .clickable(onClick = onClick),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModelFade(backdropUrl),
                contentDescription = entry.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.56f },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to tint.copy(alpha = 0.94f),
                        0.48f to tint.copy(alpha = 0.70f),
                        1f to tint.copy(alpha = 0.18f),
                    ),
                )
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to Color(0xBD090B12),
                    ),
                ),
        )
        // 左侧细长品牌光柱
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 11.dp, top = 16.dp, bottom = 16.dp)
                .width(3.dp)
                .height(48.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 22.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (entry.nativeTag.isNotBlank()) {
                Text(
                    text = entry.nativeTag,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = if (tabletLandscape) 10.5.sp else 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = entry.name,
                color = Color.White,
                fontSize = if (tabletLandscape) 20.sp else 18.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.subtitle,
                color = Color.White.copy(alpha = 0.76f),
                fontSize = if (tabletLandscape) 12.5.sp else 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 供二级页宽幕聚光舞台使用的干净影票卡 */
@Composable
internal fun ImaxGlassTicketCard(
    item: RecommendItem,
    accent: Color,
    width: Dp = 148.dp,
    rankBadge: Int? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val meta = remember(item.id) { parseItemMeta(item) }
    val shape = RoundedCornerShape(16.dp)
    val score = item.doubanRating?.takeIf { it > 0 } ?: item.rating?.takeIf { it > 0 }

    Box(
        modifier = modifier
            .then(if (width != Dp.Unspecified) Modifier.width(width) else Modifier.fillMaxWidth())
            .aspectRatio(0.68f)
            .prismPressScale()
            .shadow(if (c.isDark) 6.dp else 10.dp, shape, spotColor = c.shadowSpot)
            .clip(shape)
            .background(c.surfaceAlt)
            .prismBorder(shape, accent, 0.65.dp)
            .clickable(onClick = onClick),
    ) {
        RecommendPoster(item = item, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.80f to Color(0xCC0D0F16),
                        1f to Color(0xF50A0B11),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp),
        ) {
            Text(
                text = if (rankBadge != null) "$rankBadge. ${item.title}" else item.title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = meta.year.ifEmpty { meta.genres.firstOrNull().orEmpty() },
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                )
                if (score != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFF5BD55), modifier = Modifier.size(11.dp))
                        Spacer(Modifier.width(2.5.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f", score),
                            color = Color(0xFFF5BD55),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScoreCapsule(
    score: Double,
    isDouban: Boolean,
    onDarkMedia: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val color = if (isDouban) {
        if (onDarkMedia) Color(0xFF42D185) else c.doubanJade
    } else {
        if (onDarkMedia) Color(0xFFF5BD55) else c.gold
    }
    val textColor = if (onDarkMedia || c.isDark) Color.White else c.textPrimary
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = if (onDarkMedia || c.isDark) 0.18f else 0.12f))
            .border(0.6.dp, color.copy(alpha = 0.38f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isDouban) {
            Text("豆瓣", color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(3.dp))
        } else {
            Icon(Icons.Rounded.Star, null, tint = color, modifier = Modifier.size(10.dp))
            Spacer(Modifier.width(2.5.dp))
        }
        Text(String.format(Locale.US, "%.1f", score), color = textColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun PrismShimmer(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(14.dp)) {
    val c = Prism.colors
    val t = rememberInfiniteTransition(label = "prismShimmer")
    val x by t.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "pShimX",
    )
    val base = if (c.isDark) Color(0xFF171922) else Color(0xFFE7EBF2)
    val hi = if (c.isDark) Color(0xFF232738) else Color(0xFFF4F6FA)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(base, hi, base),
                    start = Offset(x, 0f),
                    end = Offset(x + 360f, 180f),
                ),
            ),
    )
}


/** Portrait-only brand tiles: cinematic studio windows / light adaptive streaming plaques. */
@Composable
internal fun PortraitBrandCard(
    entry: EntryDef,
    backdropUrl: String?,
    company: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Prism.colors
    val accent = Color(entry.accent)
    val tint = Color(entry.surfaceTint)
    val shape = RoundedCornerShape(16.dp)
    val foreground = if (company) Color.White else c.textPrimary
    Column(
        modifier = modifier
            .height(if (company) 112.dp else 104.dp)
            .prismPressScale(0.98f)
            .shadow(if (c.isDark) 3.dp else 5.dp, shape, spotColor = c.shadowSpot)
            .clip(shape)
            .background(if (company) tint else c.surface)
            .border(0.6.dp, if (company) Color.White.copy(alpha = .13f) else c.hairline, shape)
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (company && !backdropUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberPicModelFade(backdropUrl),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = .38f },
                )
            }
            Box(Modifier.fillMaxSize().background(
                if (company) Brush.verticalGradient(
                    0f to tint.copy(alpha = .3f),
                    .55f to tint.copy(alpha = .65f),
                    1f to tint.copy(alpha = .96f),
                ) else Brush.linearGradient(listOf(accent.copy(alpha = .08f), Color.Transparent)),
            ))
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                BrandLogo(entry.shelf, Modifier.fillMaxWidth(.80f).height(29.dp), tint = foreground)
                Spacer(Modifier.height(7.dp))
                Text(entry.name, color = foreground, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(entry.subtitle, color = foreground.copy(alpha = .63f), fontSize = 9.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
