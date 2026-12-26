@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.RuntimeState

internal enum class ProjectFilter(val label: String) {
    All("全部"), Running("运行中"), Attention("需处理"), Stopped("已停止");

    fun accepts(project: ProjectRecord): Boolean = when (this) {
        All -> true
        Running -> project.active() || project.installing()
        Attention -> project.failed()
        Stopped -> !project.active() && !project.installing() && !project.failed()
    }
}

// ---------------------------------------------------------------- 菜单（壁纸上也要有实底）

@Composable
internal fun PopupMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val palette = dialogPalette()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = palette.container) {
        CompositionLocalProvider(LocalContentColor provides palette.content) { content() }
    }
}

@Composable
internal fun MenuEntry(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val base = if (danger) MaterialTheme.colorScheme.error else dialogPalette().content
    val color = base.copy(alpha = if (enabled) 1f else 0.38f)
    DropdownMenuItem(
        text = { Text(label, color = color) },
        leadingIcon = icon?.let { vector -> { Icon(vector, null, Modifier.size(19.dp), tint = color) } },
        enabled = enabled,
        onClick = onClick,
    )
}

/** 圆形图标按钮：底色取 [tint] 的淡色，壁纸和实底上都清楚 */
@Composable
internal fun RoundAction(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 38.dp,
) {
    val shade = if (enabled) 1f else 0.4f
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f * shade))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(size * 0.52f), tint = tint.copy(alpha = shade))
    }
}

// ---------------------------------------------------------------- 列表

@Composable
internal fun ProjectListPane(
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    now: Long,
    selectedId: String?,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onOpen: (String) -> Unit,
    onLogs: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filterName by rememberSaveable { mutableStateOf(ProjectFilter.All.name) }
    val filter = ProjectFilter.valueOf(filterName)
    val visible = remember(state.projects, filter) { state.projects.filter { filter.accepts(it) } }
    val importing = state.importProgress != null

    Column(modifier.fillMaxSize()) {
        ListTopBar(state, actions, importing, onBack, onImport)
        EnvironmentStrip(state)
        if (state.projects.isNotEmpty()) {
            FilterBar(state.projects, filter) { filterName = it.name }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.importProgress?.let { progress ->
                item(key = "import-progress") {
                    Panel {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(progress.stage, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                TextButton(onClick = actions.cancelImport) { Text("取消") }
                            }
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(
                                progress.currentPath.ifEmpty { "正在读取目录" },
                                fontSize = 12.sp,
                                color = subtle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            state.importError?.let { error ->
                item(key = "import-error") { InlineBanner("导入失败", error, error = true) }
            }
            when {
                state.projects.isEmpty() -> item(key = "empty") { EmptyProjects(onImport, !importing) }
                visible.isEmpty() -> item(key = "no-match") {
                    Text(
                        "没有「${filter.label}」的项目",
                        Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        textAlign = TextAlign.Center,
                        fontSize = 13.sp,
                        color = subtle(),
                    )
                }
                else -> items(visible, key = { it.id }) { project ->
                    ProjectRow(
                        project = project,
                        available = state.runtimeAvailable,
                        now = now,
                        selected = project.id == selectedId,
                        onOpen = { onOpen(project.id) },
                        onStart = { actions.start(project.id) },
                        onStop = { actions.stop(project.id) },
                        onRestart = { actions.restart(project.id) },
                        onLogs = { onLogs(project.id) },
                        onDelete = { onDelete(project.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ListTopBar(
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    importing: Boolean,
    onBack: () -> Unit,
    onImport: () -> Unit,
) {
    val compact = rememberPageShape().shortHeight
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(if (compact) 52.dp else 62.dp).padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
        Column(Modifier.weight(1f).padding(horizontal = 2.dp)) {
            Text("Node.js 项目", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Button(
            onClick = onImport,
            enabled = !importing,
            contentPadding = PaddingValues(horizontal = 14.dp),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("导入", fontSize = 14.sp)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
            PopupMenu(menu, { menu = false }) {
                MenuEntry("重新扫描", { menu = false; actions.rescan() }, Icons.Rounded.Refresh)
                MenuEntry(
                    "全部停止",
                    { menu = false; actions.stopAll() },
                    Icons.Rounded.Stop,
                    enabled = state.projects.any { it.active() || it.installing() },
                )
            }
        }
    }
}

@Composable
private fun EnvironmentStrip(state: NodeProjectsUiState) {
    val ready = state.runtimeAvailable
    val color = if (ready) Tone.Running.color() else Tone.Failed.color()
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(if (ready) "就绪" else "不可用", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color, maxLines = 1)
        }
        runtimeFacts(state.runtimeStatus).forEach { fact -> Tag(fact, mono = true) }
    }
}

@Composable
private fun FilterBar(projects: List<ProjectRecord>, selected: ProjectFilter, onSelect: (ProjectFilter) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProjectFilter.entries.forEach { filter ->
            val on = filter == selected
            val primary = MaterialTheme.colorScheme.primary
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (on) primary.copy(alpha = 0.18f) else LocalContentColor.current.copy(alpha = 0.07f))
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    filter.label,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) primary else subtle(0.8f),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    projects.count { filter.accepts(it) }.toString(),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (on) primary else subtle(0.55f),
                )
            }
        }
    }
}
