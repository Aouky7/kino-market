package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val PreviewLimit = 256 * 1024

/** 项目目录浏览：面包屑路径、文件列表、文本预览（前 256 KiB），只读 */
@Composable
internal fun ProjectDirectoryDialog(project: ProjectRecord, dismiss: () -> Unit) {
    val palette = dialogPalette()
    val clipboard = LocalClipboardManager.current
    val root = remember(project.directory) { File(project.directory).canonicalFile }
    var current by remember(project.id) { mutableStateOf(root) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var text by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(current) {
        withContext(Dispatchers.IO) {
            runCatching {
                require(current.canonicalFile.toPath().startsWith(root.toPath())) { "目录超出当前项目范围" }
                if (current.isDirectory) {
                    files = current.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                        ?: throw IllegalStateException("无法读取目录")
                    text = null
                } else {
                    val bytes = current.inputStream().use { input ->
                        val buffer = ByteArray(PreviewLimit)
                        var size = 0
                        while (size < buffer.size) {
                            val count = input.read(buffer, size, buffer.size - size)
                            if (count < 0) break
                            size += count
                        }
                        buffer.copyOf(size)
                    }
                    text = if (bytes.any { it == 0.toByte() }) "这是二进制文件，无法预览。" else
                        bytes.toString(Charsets.UTF_8) + if (current.length() > PreviewLimit) "\n\n[仅显示前 256 KiB]" else ""
                    files = emptyList()
                }
            }.onSuccess { error = null }.onFailure { error = it.message; files = emptyList(); text = null }
        }
    }
    val relative = remember(current, root) {
        if (current == root) "/" else "/" + current.toRelativeString(root).replace(File.separatorChar, '/')
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalContentColor provides palette.content) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 24.dp).clip(RoundedCornerShape(24.dp)).background(palette.container),
            ) {
                Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { current = current.parentFile?.takeIf { current != root } ?: root }, enabled = current != root) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "上一级")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(project.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(relative, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = subtle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { clipboard.setText(AnnotatedString(current.absolutePath)) }) {
                        Icon(Icons.Rounded.ContentCopy, "复制路径", Modifier.size(19.dp))
                    }
                    IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, "关闭目录") }
                }
                HorizontalDivider(Modifier.padding(top = 6.dp), color = subtle(0.12f))
                error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                val preview = text
                if (preview != null) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(current.name, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "复制内容",
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable { clipboard.setText(AnnotatedString(preview)) }.padding(horizontal = 10.dp, vertical = 6.dp),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
                        Text(
                            preview,
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(files, key = { it.absolutePath }) { file ->
                            Row(
                                Modifier.fillMaxWidth().clickable { current = file }.padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (file.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile, null,
                                    Modifier.size(22.dp),
                                    tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else subtle(0.7f),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(file.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (file.isFile) Text(formatBytes(file.length()), fontSize = 11.sp, color = subtle(0.5f))
                            }
                        }
                        if (files.isEmpty() && error == null) {
                            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text("目录为空", color = subtle(0.5f), fontSize = 13.sp) } }
                        }
                    }
                }
            }
        }
    }
}
