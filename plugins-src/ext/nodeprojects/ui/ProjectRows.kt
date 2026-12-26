package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.RuntimeState

@Composable
internal fun ProjectRow(
    project: ProjectRecord,
    available: Boolean,
    now: Long,
    selected: Boolean,
    onOpen: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onLogs: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Panel(selected = selected, onClick = onOpen) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { StatusIndicator(project) }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        project.name,
                        Modifier.weight(1f, fill = false),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    project.packageInfo.version?.let { Tag("v$it") }
                }
                Text(
                    project.launchLabel(),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = subtle(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ProjectStatusLine(project, now)
            }
            if (project.active()) {
                RoundAction(
                    Icons.Rounded.Stop, "停止", Tone.Failed.color(), onStop,
                    enabled = project.runtimeState != RuntimeState.STOPPING,
                )
            } else {
                RoundAction(
                    Icons.Rounded.PlayArrow, "启动", Tone.Running.color(), onStart,
                    enabled = available && !project.installing(),
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "项目操作", tint = subtle(0.75f)) }
                PopupMenu(menu, { menu = false }) {
                    MenuEntry("打开详情", { menu = false; onOpen() }, Icons.Rounded.FolderOpen)
                    MenuEntry("查看日志", { menu = false; onLogs() }, Icons.Rounded.Terminal)
                    MenuEntry(
                        "重启项目",
                        { menu = false; onRestart() },
                        Icons.Rounded.Refresh,
                        enabled = available && !project.installing(),
                    )
                    MenuEntry("移除项目", { menu = false; onDelete() }, Icons.Rounded.DeleteOutline, danger = true)
                }
            }
        }
    }
}

/** 行内第三行：按状态只显示最相关的一件事 */
@Composable
private fun ProjectStatusLine(project: ProjectRecord, now: Long) {
    when {
        project.working() -> Text(
            project.operationMessage?.let { "$it · ${elapsed(project.operationStartedAt, now)}" } ?: project.statusLabel(),
            fontSize = 12.sp,
            color = Tone.Busy.color(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        project.failed() -> Text(
            project.lastError?.takeIf { it.isNotBlank() } ?: project.statusLabel(),
            fontSize = 12.sp,
            color = Tone.Failed.color(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        project.runtimeState == RuntimeState.RUNNING -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            project.ports.forEach { Tag(":$it", Tone.Running.color(), mono = true) }
            Text(
                "已运行 ${clock(now - (project.lastStartedAt ?: now))}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = subtle(),
                maxLines = 1,
            )
        }
        else -> Text(
            "${project.dependencyState.label} · ${formatTime(project.lastStartedAt)}",
            fontSize = 12.sp,
            color = subtle(0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun EmptyProjects(onImport: () -> Unit, enabled: Boolean) {
    Panel {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconTile(Icons.Rounded.FolderOpen, MaterialTheme.colorScheme.primary, size = 56.dp)
            Text("从本地目录开始", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "选择包含 package.json 或 JavaScript 入口的目录。\n不复制源码，直接在原目录管理和运行。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = subtle(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onImport, enabled = enabled) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("选择项目目录")
            }
        }
    }
}

/** 页内提示条：普通消息可关闭，错误条红色 */
@Composable
internal fun InlineBanner(
    title: String?,
    message: String,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    val tint = if (error) Tone.Failed.color() else MaterialTheme.colorScheme.primary
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = if (onDismiss != null) 2.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title != null) Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
            SelectionContainer { Text(message, fontSize = 12.sp, lineHeight = 17.sp) }
        }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭消息", Modifier.size(18.dp)) }
        }
    }
}
