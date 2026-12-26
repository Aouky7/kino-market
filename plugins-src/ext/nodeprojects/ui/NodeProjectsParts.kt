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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord

private val PanelShape = RoundedCornerShape(18.dp)

/** 统一面板：实底（或壁纸上的玻璃底）+ 细描边；[selected] 用于分栏列表的当前项 */
@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier
            .fillMaxWidth()
            .clip(PanelShape)
            .background(panelFill())
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else panelBorder(), PanelShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

@Composable
internal fun PanelDivider(start: Dp = 16.dp) {
    HorizontalDivider(
        Modifier.padding(start = start),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    )
}

@Composable
internal fun GroupTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = subtle(),
        )
        if (action != null) {
            Text(
                action,
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 2.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun IconTile(icon: ImageVector, tint: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.54f), tint = tint)
    }
}

/** 状态指示：运行中绿点缓慢呼吸，启动/安装中是小转圈，其余是实心点 */
@Composable
internal fun StatusIndicator(project: ProjectRecord, size: Dp = 12.dp) {
    val tone = project.tone()
    val color = tone.color()
    when {
        project.working() -> CircularProgressIndicator(
            Modifier.size(size + 2.dp),
            color = color,
            strokeWidth = 2.dp,
        )
        tone == Tone.Running -> {
            val pulse = rememberInfiniteTransition(label = "running")
            val ring by pulse.animateFloat(
                initialValue = 1f,
                targetValue = 2.1f,
                animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
                label = "ring",
            )
            Box(Modifier.size(size + 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(size * 0.6f).scale(ring).alpha((2.1f - ring) / 2.1f * 0.55f).background(color, CircleShape))
                Box(Modifier.size(size * 0.6f).background(color, CircleShape))
            }
        }
        else -> Box(Modifier.size(size + 4.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(size * 0.6f).background(color, CircleShape))
        }
    }
}

@Composable
internal fun StatusPill(project: ProjectRecord) {
    val color = project.tone().color()
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(project.statusLabel(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** 小标签：端口、版本、徽标 */
@Composable
internal fun Tag(text: String, color: Color = subtle(0.72f), mono: Boolean = false) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.13f)).padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 11.sp,
        color = color,
        fontWeight = FontWeight.Medium,
        fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun panelSwitchColors() = SwitchDefaults.colors(
    uncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
)

@Composable
internal fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    divider: Boolean = true,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(start = 16.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontSize = 15.sp)
                Spacer(Modifier.height(2.dp))
                Text(description, fontSize = 12.sp, lineHeight = 16.sp, color = subtle())
            }
            Switch(checked = checked, onCheckedChange = onChange, colors = panelSwitchColors())
        }
        if (divider) PanelDivider()
    }
}
