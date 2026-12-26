package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LogFilters = listOf("全部", "npm", "错误")

private fun lineColor(line: ProjectLogLine): Color = when {
    line.isError -> TerminalError
    line.category.contains("npm", true) && line.text.startsWith("npm warn", true) -> TerminalWarn
    line.category.contains("port", true) || line.category.contains("ready", true) -> TerminalOk
    line.category.contains("npm", true) -> TerminalInfo
    line.text.startsWith("$ ") -> Color.White
    else -> TerminalForeground
}

/** 深色终端面板：筛选、搜索、跟随、复制、清空都在顶部工具条里 */
@Composable
internal fun TerminalPanel(
    lines: List<ProjectLogLine>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    val scroll = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(LogFilters.first()) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(lines, filter, query) {
        lines.filter { line ->
            val byType = when (filter) {
                "错误" -> line.isError
                "npm" -> line.category.contains("npm", ignoreCase = true)
                else -> true
            }
            byType && (query.isBlank() || line.text.contains(query.trim(), ignoreCase = true))
        }
    }
    LaunchedEffect(shown.lastOrNull()?.sequence, filter, query, follow) {
        if (follow && shown.isNotEmpty()) scroll.scrollToItem(shown.lastIndex)
    }
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(TerminalBackground)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LogFilters.forEach { name -> TermChip(name, filter == name) { filter = name } }
            }
            TermIcon(Icons.Rounded.Search, "搜索", active = searching) { searching = !searching; if (!searching) query = "" }
            TermIcon(Icons.Rounded.ArrowDownward, "跟随输出", active = follow) { follow = !follow }
            TermIcon(Icons.Rounded.ContentCopy, "复制日志", enabled = shown.isNotEmpty()) {
                clipboard.setText(AnnotatedString(shown.joinToString("\n") { it.formatted() }))
            }
            TermIcon(Icons.Rounded.DeleteOutline, "清空日志", enabled = lines.isNotEmpty(), onClick = onClear)
            if (onExpand != null) TermIcon(Icons.AutoMirrored.Rounded.OpenInNew, "全屏日志", onClick = onExpand)
            if (onClose != null) TermIcon(Icons.Rounded.Close, "关闭", onClick = onClose)
        }
        if (searching) SearchField(query) { query = it }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                Text(
                    if (lines.isEmpty()) "等待输出…\n安装、启动、端口与退出信息会显示在这里。" else "没有匹配的日志",
                    color = TerminalDim, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 20.sp,
                )
            }
        } else {
            SelectionContainer(Modifier.weight(1f).fillMaxSize().clipToBounds()) {
                LazyColumn(state = scroll, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 2.dp)) {
                    items(shown, key = { "${it.taskId}:${it.sequence}" }) { line ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 1.5.dp), verticalAlignment = Alignment.Top) {
                            Text(
                                line.clockText(),
                                color = TerminalDim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 16.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.width(56.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(line.text, color = lineColor(line), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TermChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(CircleShape).background(if (on) Color(0xFF284B77) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 4.dp),
        color = if (on) TerminalForeground else TerminalDim,
        fontSize = 12.sp,
        maxLines = 1,
        softWrap = false,
        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
    )
}

@Composable
private fun TermIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(34.dp)) {
        Icon(icon, description, Modifier.size(17.dp), tint = if (active) TerminalOk else if (enabled) TerminalForeground else TerminalDim.copy(alpha = 0.4f))
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (query.isEmpty()) Text("过滤日志内容", color = TerminalDim, fontSize = 12.sp)
        BasicTextField(
            value = query, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = TerminalForeground, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(TerminalOk), modifier = Modifier.fillMaxWidth(),
        )
    }
}
