// 复制到 plugins-src/ext/<你的id>/PluginEntry.kt，并把包名最后一节改成你的插件 id（例如 ext.mytool）。
// 宿主固定反射加载 com.github.tvbox.osc.mobile.ext.<id>.PluginEntry，ProGuard 已全局保留。
package com.github.tvbox.osc.mobile.ext.hello

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab

class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        // 示例：注册一个底部导航 Tab（Compose 内容自行实现后放入这里）
        // registry.navTab(NavTab("hello.main", "示例", Icons.Outlined.Home, Icons.Outlined.Home, 90) { bottomPadding -> ... })
        // 示例：注册播放器菜单按钮（详见 zhuiju / download 的 PluginEntry.kt）
    }
}
