package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.DependencyState
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectStorageMode
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.RuntimeState

@Composable
internal fun ProjectOverview(
    project: ProjectRecord,
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    now: Long,
    callbacks: DetailCallbacks,
    onShowTerminal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canRun = state.runtimeAvailable && !project.active() && !project.installing()
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        item { RunStatusPanel(project, now, onShowTerminal) }
        item { RecentOutput(state.logs[project.id].orEmpty(), onShowTerminal) }
        if (project.packageInfo.parseError != null || project.packageInfo.warnings.isNotEmpty()) {
            item {
                Spacer(Modifier.height(12.dp))
                InlineBanner(
                    "项目检查",
                    listOfNotNull(project.packageInfo.parseError).plus(project.packageInfo.warnings).joinToString("\n"),
                    error = true,
                )
            }
        }
        item { GroupTitle("项目信息") }
        item { ProjectInfoPanel(project, state.runtimeStatus) }
        item { GroupTitle("依赖") }
        item { DependencyPanel(project, actions, canRun, callbacks.clean) }
        if (project.packageInfo.scripts.isNotEmpty()) {
            item { GroupTitle("Scripts", action = null) }
            item { ScriptsPanel(project, canRun) { actions.runCommand(project.id, "npm run ${quoteScript(it)}") } }
        }
        item {
            TextButton(
                onClick = callbacks.delete,
                Modifier.padding(top = 16.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = Tone.Failed.color()),
            ) {
                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("从管理器移除项目")
            }
        }
    }
}

/** script 名只含安全字符时原样传，否则加引号，避免终端把它当成多个参数 */
private fun quoteScript(name: String): String =
    if (name.all { it.isLetterOrDigit() || it in "-_:." }) name else quoteArgument(name)

@Composable
private fun RunStatusPanel(project: ProjectRecord, now: Long, onShowTerminal: () -> Unit) {
    Panel {
        Column(Modifier.padding(vertical = 4.dp)) {
            val running = project.runtimeState == RuntimeState.RUNNING
            InfoRow("状态", project.statusLabel() + (if (running) " · ${clock(now - (project.lastStartedAt ?: now))}" else ""))
            project.portsLabel()?.let { InfoRow("监听端口", it, mono = true) }
            project.pid?.let { InfoRow("进程 PID", it.toString(), mono = true) }
            project.lastExitCode?.takeIf { !project.active() }?.let { InfoRow("上次退出码", it.toString(), mono = true) }
            InfoRow("最近启动", formatTime(project.lastStartedAt), divider = false)
            if (project.working()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        "${project.operationMessage ?: project.statusLabel()} · ${elapsed(project.operationStartedAt, now)}",
                        fontSize = 12.sp,
                        color = Tone.Busy.color(),
                    )
                }
            }
            project.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    InlineBanner("最近错误", error, error = true)
                    TextButton(onClick = onShowTerminal) { Text("查看终端输出") }
                }
            }
        }
    }
}

@Composable
private fun RecentOutput(lines: List<ProjectLogLine>, onOpen: () -> Unit) {
    if (lines.isEmpty()) return
    Spacer(Modifier.height(12.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TerminalBackground)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("最近输出", fontSize = 11.sp, color = TerminalDim, fontWeight = FontWeight.Medium)
        lines.takeLast(6).forEach { line ->
            Text(
                line.text,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                fontFamily = FontFamily.Monospace,
                color = if (line.isError) TerminalError else TerminalForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProjectInfoPanel(project: ProjectRecord, runtimeStatus: String) {
    Panel {
        Column(Modifier.padding(vertical = 4.dp)) {
            InfoRow("启动命令", project.launchLabel(), mono = true)
            InfoRow("项目目录", project.directory, mono = true, copy = true)
            InfoRow("工作目录", project.config.cwd.ifBlank { "." }, mono = true)
            InfoRow("存储方式", if (project.storageMode == ProjectStorageMode.LINKED) "原目录运行" else "应用内副本（旧版）")
            InfoRow("运行环境", runtimeStatus, divider = false)
        }
    }
}

@Composable
private fun DependencyPanel(project: ProjectRecord, actions: NodeProjectsActions, canRun: Boolean, clean: () -> Unit) {
    Panel {
        Column(Modifier.padding(vertical = 4.dp)) {
            InfoRow("状态", project.dependencyState.label, tone = if (project.dependencyState == DependencyState.FAILED) Tone.Failed else null)
            InfoRow("依赖数量", "${project.packageInfo.dependencies.size} 个生产依赖 · ${project.packageInfo.devDependencies.size} 个开发依赖")
            InfoRow("锁文件", if (project.packageInfo.hasLockfile) "package-lock.json（可用 npm ci）" else "未发现，将使用 npm install")
            project.installDurationMs?.let { InfoRow("上次安装耗时", duration(it)) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (project.installing()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { actions.cancelTask(project.id) }) { Text("取消安装") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(onClick = { actions.install(project.id, InstallMode.AUTO) }, enabled = canRun) { Text("安装依赖") }
                    OutlinedButton(onClick = { actions.install(project.id, InstallMode.REINSTALL) }, enabled = canRun) { Text("重新安装") }
                    TextButton(onClick = clean, enabled = !project.active() && !project.installing()) { Text("清理依赖") }
                }
            }
        }
    }
}

@Composable
private fun ScriptsPanel(project: ProjectRecord, canRun: Boolean, run: (String) -> Unit) {
    val entries = project.packageInfo.scripts.entries.toList()
    Panel {
        entries.forEachIndexed { index, (name, command) ->
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        command,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = subtle(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RoundAction(Icons.Rounded.PlayArrow, "运行 $name", Tone.Running.color(), { run(name) }, enabled = canRun, size = 34.dp)
            }
            if (index < entries.lastIndex) PanelDivider()
        }
    }
}

@Composable
internal fun InfoRow(
    label: String,
    value: String,
    mono: Boolean = false,
    copy: Boolean = false,
    divider: Boolean = true,
    tone: Tone? = null,
) {
    val clipboard = LocalClipboardManager.current
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = if (copy) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.width(88.dp), fontSize = 13.sp, lineHeight = 18.sp, color = subtle())
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    value,
                    Modifier.then(if (mono && copy) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                    color = tone?.color() ?: androidx.compose.ui.graphics.Color.Unspecified,
                    maxLines = if (mono && copy) 1 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (copy) {
                IconButton(onClick = { clipboard.setText(AnnotatedString(value)) }, Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.ContentCopy, "复制$label", Modifier.size(15.dp), tint = subtle())
                }
            }
        }
        if (divider) PanelDivider()
    }
}
