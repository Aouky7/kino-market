package com.github.tvbox.osc.mobile.ext.zhuiju.ui.follow

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuPages
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuStyle
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.rememberZhuijuStyle
import com.github.tvbox.osc.mobile.extension.DetailTabContext
import com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator
import com.github.tvbox.osc.mobile.extension.TmdbPanelContext

/** 站源详情页「追更」页签（播放器下方）：正在看哪集、看完自动标记都在这里显示 */
@Composable
fun ZhuijuFollowTab(ctx: DetailTabContext) {
    val style = rememberZhuijuStyle(dark = if (ctx.dark) true else null)
    val navigator = LocalExtensionNavigator.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
    ) {
        ZhuijuFollowCard(
            title = ctx.title,
            year = ctx.year,
            vodId = ctx.vodId,
            sourceKey = ctx.sourceKey,
            isMovieHint = ctx.isMovieHint,
            knownTmdbId = ctx.tmdbId?.toIntOrNull(),
            style = style,
            showKey = ctx.showKey,
            onConnectTrakt = { navigator.openPage(ZhuijuPages.TRAKT) },
        )
    }
}

/** TMDB 影片页「追更」玻璃面板：tmdb id 已知，直接出追更卡 */
@Composable
fun ZhuijuTmdbPanel(ctx: TmdbPanelContext) {
    val scheme = MaterialTheme.colorScheme
    val style = if (ctx.hasSheetHeader) {
        ZhuijuStyle.immersive(scheme.primary).copy(
            panel = scheme.surfaceContainerLow, panelStrong = scheme.surfaceContainerHighest,
            hairline = scheme.outlineVariant, divider = scheme.outlineVariant,
            textPrimary = scheme.onSurface, textSecondary = scheme.onSurfaceVariant, textMuted = scheme.outline,
        )
    } else ZhuijuStyle.immersive(com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current.dark)
    val gutter = if (ctx.hasSheetHeader) 16.dp else 20.dp
    val navigator = LocalExtensionNavigator.current
    Column(Modifier.fillMaxSize()) {
        if (!ctx.hasSheetHeader) Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("追更", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xEBFFFFFF))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = ctx.dismiss) {
                Icon(Icons.Rounded.Close, "关闭", tint = Color(0x8AFFFFFF), modifier = Modifier.size(20.dp))
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = gutter, top = 6.dp, end = gutter, bottom = 28.dp),
        ) {
            ZhuijuFollowCard(
                title = ctx.title,
                year = ctx.year,
                vodId = ctx.vodId,
                sourceKey = ctx.sourceKey,
                isMovieHint = ctx.isMovie,
                knownTmdbId = ctx.tmdbId,
                style = style,
                showKey = "tmdb_panel_${ctx.tmdbId}",
                onConnectTrakt = {
                    ctx.dismiss()
                    navigator.openPage(ZhuijuPages.TRAKT)
                },
            )
        }
    }
}
