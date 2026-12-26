package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectStorageMode
import kotlinx.coroutines.delay

/**
 * 页面入口。竖屏：列表 → 详情两级；横屏够宽：左列表右详情。
 * 只依赖本插件自己的 UI 组件，壁纸与否由 [onWallpaper] 在组件内部处理。
 */
@Composable
fun NodeProjectsScreen(
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    onBack: () -> Unit,
) {
    val shape = rememberPageShape()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var logProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var directoryProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var cleanProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val importAction = rememberProjectDirectoryPicker(actions.importProject)

    // 横屏分栏时右侧总要有内容：没选就默认第一个
    val selected = state.projects.firstOrNull { it.id == selectedId } ?: if (shape.split) state.projects.firstOrNull() else null

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    BackHandler(enabled = !shape.split && selected != null) { selectedId = null }

    val callbacksFor = { project: ProjectRecord ->
        DetailCallbacks(
            openDirectory = { directoryProjectId = project.id },
            openLogs = { logProjectId = project.id },
            delete = { deleteProjectId = project.id },
            clean = { cleanProjectId = project.id },
        )
    }

    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1280.dp).fillMaxSize()) {
            state.message?.let { message ->
                InlineBanner(null, message, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), onDismiss = actions.dismissMessage)
            }
            val list: @Composable (Modifier) -> Unit = { modifier ->
                ProjectListPane(
                    state = state,
                    actions = actions,
                    now = now,
                    selectedId = selected?.id,
                    onBack = onBack,
                    onImport = importAction,
                    onOpen = { selectedId = it },
                    onLogs = { logProjectId = it },
                    onDelete = { deleteProjectId = it },
                    modifier = modifier,
                )
            }
            when {
                shape.split -> Row(Modifier.weight(1f).fillMaxSize()) {
                    list(Modifier.width(if (shape.widthDp >= 900) 400.dp else 320.dp).fillMaxHeight())
                    Box(Modifier.width(1.dp).fillMaxHeight().background(subtle(0.1f)))
                    if (selected != null) {
                        ProjectDetailPane(
                            selected, state, actions, now, callbacksFor(selected), onBack = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
                selected == null -> list(Modifier.weight(1f))
                else -> ProjectDetailPane(
                    selected, state, actions, now, callbacksFor(selected), onBack = { selectedId = null },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    state.projects.firstOrNull { it.id == logProjectId }?.let { project ->
        FullscreenLog(project, state.logs[project.id].orEmpty(), onClear = { actions.clearLogs(project.id) }, onDismiss = { logProjectId = null })
    }
    state.projects.firstOrNull { it.id == directoryProjectId }?.let { project ->
        ProjectDirectoryDialog(project) { directoryProjectId = null }
    }
    state.projects.firstOrNull { it.id == deleteProjectId }?.let { project ->
        val palette = dialogPalette()
        AlertDialog(
            onDismissRequest = { deleteProjectId = null },
            containerColor = palette.container,
            titleContentColor = palette.content,
            textContentColor = palette.content.copy(alpha = 0.8f),
            title = { Text("删除 ${project.name}？") },
            text = {
                Text(
                    if (project.storageMode == ProjectStorageMode.LINKED) {
                        "将停止此项目并移除管理记录和日志。原目录、源码、配置与 node_modules 都会保留。"
                    } else {
                        "将停止此项目并删除旧版保存在应用内的副本及管理记录。最初选择的目录会保留。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { actions.delete(project.id); deleteProjectId = null }) {
                    Text("删除项目", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleteProjectId = null }) { Text("取消") } },
        )
    }
    state.projects.firstOrNull { it.id == cleanProjectId }?.let { project ->
        val palette = dialogPalette()
        AlertDialog(
            onDismissRequest = { cleanProjectId = null },
            containerColor = palette.container,
            titleContentColor = palette.content,
            textContentColor = palette.content.copy(alpha = 0.8f),
            title = { Text("清理项目依赖？") },
            text = { Text("将删除 ${project.directory}/node_modules。需要这些依赖的启动命令会失败，重新安装后可恢复。") },
            confirmButton = {
                TextButton(onClick = { actions.cleanDependencies(project.id); cleanProjectId = null }) { Text("清理依赖") }
            },
            dismissButton = { TextButton(onClick = { cleanProjectId = null }) { Text("取消") } },
        )
    }
}
