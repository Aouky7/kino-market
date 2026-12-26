package com.github.tvbox.osc.mobile.ext.nodeprojects

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.ext.nodeprojects.ui.NodeProjectsRoute
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/** Project management is discovered through the public extension registry. */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.settingsEntry(SettingsEntry(
            id = "nodeprojects.manager",
            group = "服务与存储",
            title = "Node.js 项目",
            icon = Icons.Outlined.FolderOpen,
            iconColor = Color(0xFF16815D),
            value = { "导入、安装依赖与运行" },
            onClick = { it.openPage(PAGE) },
        ))
        registry.page(ExtensionPage(id = PAGE, wallpaper = true) { back ->
            NodeProjectsRoute(onBack = back)
        })
        registry.onAppStart { context -> NodeProjectsController.get(context).autoStartProjects() }
    }

    private companion object { const val PAGE = "nodeprojects.home" }
}
