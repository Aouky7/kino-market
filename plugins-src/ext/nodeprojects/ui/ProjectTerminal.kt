package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord

/** 终端 Tab：日志面板铺满，底部是命令输入栏 */
@Composable
internal fun ProjectTerminal(
    project: ProjectRecord,
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var command by rememberSaveable(project.id) { mutableStateOf("") }
    val history = state.commandHistory[project.id].orEmpty()
    val canRun = state.runtimeAvailable && !project.active() && !project.installing()
    fun submit() {
        if (command.isBlank() || !canRun) return
        actions.runCommand(project.id, command.trim())
        command = ""
    }
    Column(modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp).imePadding()) {
        TerminalPanel(
            state.logs[project.id].orEmpty(),
            onClear = { actions.clearLogs(project.id) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onExpand = onExpand,
        )
        if (history.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                history.takeLast(8).asReversed().forEach { item ->
                    Text(
                        item,
                        Modifier
                            .widthIn(max = 220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                            .clickable { command = item }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = subtle(0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        CommandBar(command, { command = it }, canRun, ::submit, Modifier.padding(top = 8.dp))
        if (!canRun && project.active()) {
            Text("项目运行中，停止后才能执行命令", Modifier.padding(top = 6.dp, start = 4.dp), fontSize = 11.sp, color = subtle(0.5f))
        }
    }
}

@Composable
private fun CommandBar(command: String, onChange: (String) -> Unit, enabled: Boolean, onSubmit: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TerminalBackground).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$", color = TerminalOk, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (command.isEmpty()) {
                Text(
                    "npm run build  /  node scripts/check.js",
                    color = TerminalDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = command,
                onValueChange = onChange,
                enabled = enabled,
                textStyle = TextStyle(color = TerminalForeground, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(TerminalOk),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val ready = enabled && command.isNotBlank()
        RoundAction(Icons.Rounded.PlayArrow, "执行", if (ready) TerminalOk else TerminalDim, onSubmit, enabled = ready, size = 36.dp)
    }
}

/** 全屏日志：和终端 Tab 同一套面板 */
@Composable
internal fun FullscreenLog(project: ProjectRecord, lines: List<ProjectLogLine>, onClear: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().padding(10.dp).clip(RoundedCornerShape(20.dp)).background(TerminalBackground)) {
            Text(
                project.name,
                Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                color = TerminalForeground,
                fontSize = 14.sp,
                maxLines = 1,
            )
            TerminalPanel(lines, onClear, Modifier.weight(1f).fillMaxWidth(), onClose = onDismiss)
        }
    }
}
