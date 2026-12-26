package com.github.tvbox.osc.mobile.ext.download

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.PlaybackItem
import com.github.tvbox.osc.mobile.extension.PlayerMenuAction
import com.github.tvbox.osc.mobile.extension.SettingsEntry

/** Registers the download extension with the source-built host; engine logic stays in DownloadCore. */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.onAppStart { context -> DownloadCore.attach(context) }
        registry.settingsEntry(
            SettingsEntry(
                id = "download.manager",
                group = "服务与存储",
                title = "下载管理",
                icon = Icons.Rounded.Download,
                iconColor = Color(0xFF2196F3),
                order = 20,
                value = { DownloadCore.summaryLive() },
                onClick = { DownloadCore.openManager() },
            ),
        )
        // 播放页菜单里的「下载」和起播后的链接刷新由插件自己登记，本体不写死下载。
        registry.playerMenu(
            PlayerMenuAction(
                id = "download.enqueue",
                label = "下载",
                icon = Icons.Rounded.Download,
                order = 40,
                onClick = { item -> enqueueFromPlayer(item) },
            ),
        )
        registry.onPlaybackStart { item -> DownloadCore.refreshFromPlay(item.url, item.headers, item.title) }
    }

    private fun enqueueFromPlayer(item: PlaybackItem) {
        val id = DownloadCore.enqueue(item.url, item.headers, item.title)
        val context = com.github.tvbox.osc.base.App.getInstance() ?: return
        Toast.makeText(context, if (id != null) "已加入下载" else "没有可下载的内容", Toast.LENGTH_SHORT).show()
    }
}
