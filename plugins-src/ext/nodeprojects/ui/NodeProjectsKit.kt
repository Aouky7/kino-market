package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.DependencyState
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.RuntimeState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 本插件界面只依赖 Compose、extension 公开接口和插件自己的包，
 * 不引用宿主 ui.* 包——独立 SDK 工程里只有公开 API，引用它们会编译失败。
 *
 * 壁纸模式：宿主在 ExtensionPage(wallpaper = true) 且壁纸启用时，会把 MaterialTheme 的
 * surface 系颜色全部设成透明、onSurface 换成壁纸文字色。这里据此识别壁纸，
 * 面板、弹窗自己画底色，不依赖宿主的 BaseThemeOverlay。
 */

// ---------------------------------------------------------------- 窗口形状

internal data class PageShape(val widthDp: Int, val heightDp: Int) {
    val landscape: Boolean get() = widthDp > heightDp

    /** 横屏且够宽：左列表右详情 */
    val split: Boolean get() = landscape && widthDp >= 560

    /** 手机横放，竖向空间紧 */
    val shortHeight: Boolean get() = heightDp < 480
}

@Composable
internal fun rememberPageShape(): PageShape {
    val config = LocalConfiguration.current
    return PageShape(config.screenWidthDp, config.screenHeightDp)
}

// ---------------------------------------------------------------- 配色

@Composable
internal fun onWallpaper(): Boolean = MaterialTheme.colorScheme.surface.alpha < 0.05f

/** 当前内容文字是浅色（深色主题或深色壁纸） */
@Composable
internal fun lightContent(): Boolean = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f

@Composable
internal fun subtle(alpha: Float = 0.62f): Color = LocalContentColor.current.copy(alpha = alpha)

@Composable
internal fun panelFill(): Color = when {
    !onWallpaper() -> MaterialTheme.colorScheme.surfaceContainerLow
    lightContent() -> Color(0xFF0B0F16).copy(alpha = 0.58f)
    else -> Color.White.copy(alpha = 0.74f)
}

@Composable
internal fun panelBorder(): Color = when {
    !onWallpaper() -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    lightContent() -> Color.White.copy(alpha = 0.14f)
    else -> Color.Black.copy(alpha = 0.08f)
}

internal class DialogPalette(val container: Color, val content: Color)

/** 弹窗在壁纸上不能透明，按文字深浅选一个实底 */
@Composable
internal fun dialogPalette(): DialogPalette {
    val scheme = MaterialTheme.colorScheme
    return when {
        !onWallpaper() -> DialogPalette(scheme.surfaceContainerHigh, scheme.onSurface)
        lightContent() -> DialogPalette(Color(0xFF1C2028), Color(0xFFE8ECF2))
        else -> DialogPalette(Color(0xFFF7F8FA), Color(0xFF14181F))
    }
}

internal val TerminalBackground = Color(0xFF0D1117)
internal val TerminalForeground = Color(0xFFD5E0EE)
internal val TerminalDim = Color(0xFF7D8A9C)
internal val TerminalError = Color(0xFFFF9EAA)
internal val TerminalWarn = Color(0xFFFFD580)
internal val TerminalOk = Color(0xFF7DDBB4)
internal val TerminalInfo = Color(0xFFAFC9FF)

internal enum class Tone { Running, Busy, Failed, Idle }

@Composable
internal fun Tone.color(): Color {
    val light = lightContent()
    return when (this) {
        Tone.Running -> if (light) Color(0xFF55D8AA) else Color(0xFF16815D)
        Tone.Busy -> if (light) Color(0xFF8CB8FF) else Color(0xFF3973E6)
        Tone.Failed -> if (light) Color(0xFFFF929D) else Color(0xFFD14B58)
        Tone.Idle -> if (light) Color(0xFFC0C8D2) else Color(0xFF77808C)
    }
}

// ---------------------------------------------------------------- 项目状态

private val ActiveStates = setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING)

internal fun ProjectRecord.active() = runtimeState in ActiveStates
internal fun ProjectRecord.installing() = dependencyState == DependencyState.INSTALLING
internal fun ProjectRecord.failed() = runtimeState in setOf(RuntimeState.FAILED, RuntimeState.TIMED_OUT) ||
    (runtimeState == RuntimeState.EXITED && lastExitCode != 0) || dependencyState == DependencyState.FAILED

/** 有后台任务在跑：启动中、停止中或安装依赖 */
internal fun ProjectRecord.working() = installing() || (active() && runtimeState != RuntimeState.RUNNING)
internal fun ProjectRecord.statusLabel() = if (installing()) "安装中" else runtimeState.label
internal fun ProjectRecord.launchLabel() =
    config.script?.let { "npm run $it" } ?: config.entry ?: packageInfo.detectedEntry ?: "入口待配置"

internal fun ProjectRecord.tone(): Tone = when {
    installing() -> Tone.Busy
    failed() -> Tone.Failed
    runtimeState == RuntimeState.RUNNING -> Tone.Running
    runtimeState in setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.STOPPING) -> Tone.Busy
    else -> Tone.Idle
}

internal fun ProjectRecord.portsLabel(): String? = ports.takeIf { it.isNotEmpty() }?.joinToString(" · ") { ":$it" }

/** 运行环境摘要拆成独立标签：控制器拼的是 "Node v24 · npm 10.9 · x86_64 · 最多 4 个任务" */
internal fun runtimeFacts(status: String): List<String> = status.split(" · ")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .map { part ->
        val slots = Regex("^最多 (\\d+) 个任务$").find(part)
        if (slots == null) part else "${slots.groupValues[1]} 个任务槽"
    }

// ---------------------------------------------------------------- 格式化

internal fun duration(ms: Long): String = when {
    ms < 60_000 -> "${ms / 1000} 秒"
    ms < 3_600_000 -> "${ms / 60_000} 分 ${(ms / 1000) % 60} 秒"
    else -> "${ms / 3_600_000} 时 ${(ms / 60_000) % 60} 分"
}

internal fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total / 60) % 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%02d:%02d", m, s)
}

internal fun elapsed(start: Long?, now: Long): String =
    if (start == null) "等待任务" else "已用时 ${duration((now - start).coerceAtLeast(0))}"

internal fun formatTime(at: Long?): String =
    at?.let { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it)) } ?: "尚未启动"

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

internal fun ProjectLogLine.clockText(): String = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(timestamp))
internal fun ProjectLogLine.formatted(): String = "${clockText()} [$category] $text"
internal fun quoteArgument(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
