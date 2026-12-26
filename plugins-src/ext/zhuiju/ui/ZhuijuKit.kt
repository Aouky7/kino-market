package com.github.tvbox.osc.mobile.ext.zhuiju.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.wallpaper.borderColor
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.secondaryTextColor
import com.github.tvbox.osc.mobile.ui.wallpaper.textColor
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText

/** 追剧扩展登记的整页 id */
object ZhuijuPages {
    /** 追更与剧评：Trakt 账号、剧评服务、中转地址都在这一页 */
    const val SETTINGS = "zhuiju.settings"
    /** 「连接 Trakt」入口跳的也是这一页 */
    const val TRAKT = SETTINGS
    const val RECOMMEND_SETTING = "zhuiju.recommend-setting"
}

/**
 * 追更界面的配色，和历史页、收藏页同一套「影院」语言：
 * 主按钮黑白单色胶囊（[ink] / [onInk]），强调色 [accent] 只用在「今天」「新」「进度」三处。
 */
data class ZhuijuStyle(
    val dark: Boolean,
    val panel: Color,
    val panelStrong: Color,
    val hairline: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val ink: Color,
    val onInk: Color,
) {
    companion object {
        /** 壁纸态：不铺底只留描边，文字随壁纸文字模式 */
        fun ofWallpaper(wallpaper: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState, scheme: ColorScheme): ZhuijuStyle {
            val border = wallpaper.borderColor()
            val light = wallpaper.useLightText
            return ZhuijuStyle(
                dark = light,
                panel = (if (light) Color.White else Color.Black).copy(alpha = 0.04f),
                panelStrong = (if (light) Color.White else Color.Black).copy(alpha = 0.08f),
                hairline = border,
                divider = border.copy(alpha = if (light) 0.45f else 0.55f),
                textPrimary = wallpaper.textColor(),
                textSecondary = wallpaper.secondaryTextColor(),
                textMuted = wallpaper.secondaryTextColor().copy(alpha = 0.85f),
                accent = if (light) Color(0xFF8AD6FF) else scheme.primary,
                ink = if (light) Color.White else Color(0xFF111111),
                onInk = if (light) Color(0xFF111111) else Color.White,
            )
        }

        fun of(dark: Boolean, scheme: ColorScheme): ZhuijuStyle =
            if (dark) immersive(accent = Color(0xFF8AD6FF)) else ZhuijuStyle(
                dark = false,
                panel = scheme.surfaceContainerHighest.copy(alpha = 0.55f),
                panelStrong = scheme.surfaceContainerHighest.copy(alpha = 0.9f),
                hairline = scheme.outlineVariant.copy(alpha = 0.6f),
                divider = scheme.outlineVariant.copy(alpha = 0.4f),
                textPrimary = scheme.onSurface,
                textSecondary = scheme.onSurfaceVariant,
                textMuted = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                accent = scheme.primary,
                ink = Color(0xFF111111),
                onInk = Color.White,
            )

        /** 深色玻璃：沉浸式详情页、TMDB 页面板 */
        fun immersive(accent: Color): ZhuijuStyle = ZhuijuStyle(
            dark = true,
            panel = Color(0x40000000),
            panelStrong = Color(0x66000000),
            hairline = Color(0x24FFFFFF),
            divider = Color(0x17FFFFFF),
            textPrimary = Color.White,
            textSecondary = Color.White.copy(alpha = 0.72f),
            textMuted = Color.White.copy(alpha = 0.54f),
            accent = accent,
            ink = Color.White,
            onInk = Color(0xFF111111),
        )
    }
}

/** 页面级配色：有壁纸时跟壁纸，否则按主题深浅 */
@Composable
fun rememberZhuijuStyle(dark: Boolean? = null): ZhuijuStyle {
    val scheme = MaterialTheme.colorScheme
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    return if (wallpaper.isActive) ZhuijuStyle.ofWallpaper(wallpaper, scheme)
    else ZhuijuStyle.of(dark ?: (scheme.background.luminance() < 0.4f), scheme)
}

/** 海报 / 剧照，统一圆角与占位底色 */
@Composable
fun ZhuijuImage(url: String, width: Dp, height: Dp, radius: Dp = 8.dp) {
    ZhuijuPicture(url, Modifier.width(width).height(height).clip(RoundedCornerShape(radius)))
}

@Composable
fun ZhuijuPicture(url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 某一集的剧照：集剧照 > 剧照背景 > 海报；先用缓存，没有再去 TMDB 取 */
@Composable
fun rememberStill(follow: ZhuijuFollow, season: Int, number: Int): State<String> {
    val initial = ZhuijuMeta.cachedStill(follow, season, number) ?: follow.backdrop.ifEmpty { follow.poster }
    return produceState(initial, follow.key, season, number) {
        value = runCatching { ZhuijuMeta.stillUrl(follow, season, number) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: initial
    }
}

/** 点击 + 长按 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.zhuijuClickable(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier =
    combinedClickable(onClick = onClick, onLongClick = onLongClick)

/** 黑白单色胶囊主按钮；[filled] = false 时是描边次按钮 */
@Composable
fun ZhuijuPill(
    text: String,
    style: ZhuijuStyle,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .clip(shape)
            .then(if (filled) Modifier.background(style.ink) else Modifier.border(0.8.dp, style.hairline, shape))
            .zhuijuClickable(onClick)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(if (compact) 14.dp else 16.dp), tint = if (filled) style.onInk else style.textPrimary)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            fontSize = if (compact) 12.sp else 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (filled) style.onInk else style.textPrimary,
            maxLines = 1,
        )
    }
}

/** 小角标：已看 / 新 / 首播 / 季终 */
@Composable
fun ZhuijuBadge(text: String, color: Color, filled: Boolean = false) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (filled) color else color.copy(alpha = 0.18f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (filled) Color.White else color, maxLines = 1)
    }
}

/** 进度环（待看货架） */
@Composable
fun ZhuijuProgressRing(fraction: Float, size: Dp, stroke: Dp, color: Color, track: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val width = stroke.toPx()
        val inset = width / 2
        val arc = Size(this.size.width - width, this.size.height - width)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(width))
        drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arc, style = Stroke(width, cap = StrokeCap.Round))
    }
}

/** 同步状态小圆点：已同步 / 同步中 / 有失败 / 仅本机 */
@Composable
fun ZhuijuSyncDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(7.dp).clip(CircleShape).background(color))
}

fun zhuijuOpenUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** 在 Trakt 打开这部剧（有 trakt id 直达，否则按 tmdb id 跳搜索） */
fun zhuijuTraktUrl(follow: ZhuijuFollow): String = when {
    follow.traktId != null -> "https://trakt.tv/${if (follow.isMovie) "movies" else "shows"}/${follow.traktId}"
    follow.tmdbId != null -> "https://trakt.tv/search/tmdb/${follow.tmdbId}?id_type=${if (follow.isMovie) "movie" else "show"}"
    else -> "https://trakt.tv/search?query=${Uri.encode(follow.title)}"
}

/**
 * 播出平台标：有台标时放在浅色圆角底上（TMDB 台标多是透明底的彩色 / 深色字，深色主题上要垫底才看得清），
 * 没台标时是平台名小胶囊。
 */
@Composable
fun ZhuijuPlatformBadge(
    platform: com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlatform,
    textColor: Color,
    fill: Color,
    height: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    if (platform.logo.isNotEmpty()) {
        Box(
            modifier
                .height(height)
                .widthIn(min = height, max = height * 3.2f)
                .clip(shape)
                .background(Color(0xFFF4F4F6))
                .padding(horizontal = 6.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = rememberPicModel(platform.logo),
                contentDescription = platform.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxHeight(),
            )
        }
    } else {
        Text(
            platform.name,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            modifier = modifier.clip(shape).background(fill).padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}
