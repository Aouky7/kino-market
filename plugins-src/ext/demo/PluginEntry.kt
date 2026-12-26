package com.github.tvbox.osc.mobile.ext.demo

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab

/**
 * 独立插件示例：只通过 MobileExtension 和 ExtensionRegistry 接入宿主。
 * 计算器本身的解析逻辑位于 CalculatorEngine，不依赖宿主业务代码。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.navTab(
            NavTab(
                id = "demo.calculator",
                label = "计算器",
                icon = Icons.Outlined.Home,
                activeIcon = Icons.Outlined.Home,
                order = 60,
            ) { bottomPadding ->
                CalculatorScreen(bottomPadding = bottomPadding)
            },
        )
    }
}
