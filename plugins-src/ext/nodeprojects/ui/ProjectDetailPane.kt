@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.RuntimeState

internal enum class DetailTab(val label: String) { Overview("概览"), Terminal("终端"), Config("配置") }

internal class DetailCallbacks(
    val openDirectory: () -> Unit,
    val openLogs: () -> Unit,
    val delete: () -> Unit,
    val clean: () -> Unit,
)

@Composable
internal fun ProjectDetailPane(
    project: ProjectRecord,
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    now: Long,
    callbacks: DetailCallbacks,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var tabName by rememberSaveable(project.id) { mutableStateOf(DetailTab.Overview.name) }
    val tab = DetailTab.valueOf(tabName)
    Column(modifier.fillMaxSize()) {
        DetailTopBar(project, onBack, callbacks)
        DetailCommandRow(project, state, actions, callbacks)
        DetailTabBar(tab) { tabName = it.name }
        when (tab) {
            DetailTab.Overview -> ProjectOverview(
                project, state, actions, now, callbacks,
                onShowTerminal = { tabName = DetailTab.Terminal.name },
                modifier = Modifier.weight(1f),
            )
            DetailTab.Terminal -> ProjectTerminal(
                project, state, actions, callbacks.openLogs, Modifier.weight(1f),
            )
            DetailTab.Config -> ProjectConfigForm(project, actions, Modifier.weight(1f))
        }
    }
}

@Composable
private fun DetailTopBar(project: ProjectRecord, onBack: (() -> Unit)?, callbacks: DetailCallbacks) {
    val compact = rememberPageShape().shortHeight
    Row(
        Modifier.fillMaxWidth().height(if (compact) 52.dp else 62.dp).padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回列表") }
        }
        IconTile(Icons.Rounded.Code, project.tone().color(), size = 36.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    project.name,
                    Modifier.weight(1f, fill = false),
                    fontSize = 17.sp,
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
        }
        IconButton(onClick = callbacks.openDirectory) { Icon(Icons.Rounded.FolderOpen, "浏览项目目录") }
    }
}

@Composable
private fun DetailCommandRow(
    project: ProjectRecord,
    state: NodeProjectsUiState,
    actions: NodeProjectsActions,
    callbacks: DetailCallbacks,
) {
    val context = LocalContext.current
    val usable = state.runtimeAvailable && !project.installing()
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (project.active()) {
                Button(
                    onClick = { actions.stop(project.id) },
                    enabled = project.runtimeState != RuntimeState.STOPPING,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(Icons.Rounded.Stop, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("停止")
                }
            } else {
                Button(onClick = { actions.start(project.id) }, enabled = usable, modifier = Modifier.height(40.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("启动")
                }
            }
            RoundAction(Icons.Rounded.Refresh, "重启项目", MaterialTheme.colorScheme.primary, { actions.restart(project.id) }, enabled = usable, size = 40.dp)
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "更多操作") }
                PopupMenu(menu, { menu = false }) {
                    MenuEntry(
                        "安装依赖",
                        { menu = false; actions.install(project.id, InstallMode.AUTO) },
                        enabled = state.runtimeAvailable && !project.active() && !project.installing(),
                    )
                    MenuEntry(
                        "重新安装依赖",
                        { menu = false; actions.install(project.id, InstallMode.REINSTALL) },
                        enabled = state.runtimeAvailable && !project.active() && !project.installing(),
                    )
                    MenuEntry("清理依赖", { menu = false; callbacks.clean() }, enabled = !project.active() && !project.installing())
                    MenuEntry("移除项目", { menu = false; callbacks.delete() }, Icons.Rounded.DeleteOutline, danger = true)
                }
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatusPill(project)
            project.ports.forEach { port ->
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Tone.Running.color().copy(alpha = 0.14f))
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:$port")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(":$port", fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = Tone.Running.color())
                    Spacer(Modifier.width(3.dp))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, "在浏览器打开 $port", Modifier.size(12.dp), tint = Tone.Running.color())
                }
            }
            Tag(project.dependencyState.label, mono = false)
        }
    }
}

@Composable
private fun DetailTabBar(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            DetailTab.entries.forEach { tab ->
                val on = tab == selected
                Column(
                    Modifier.weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).clickable { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tab.label,
                        Modifier.padding(vertical = 10.dp),
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) primary else subtle(0.75f),
                    )
                    Box(Modifier.width(24.dp).height(2.5.dp).background(if (on) primary else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
                }
            }
        }
        PanelDivider(start = 0.dp)
    }
}
