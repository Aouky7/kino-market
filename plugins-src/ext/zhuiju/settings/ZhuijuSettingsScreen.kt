package com.github.tvbox.osc.mobile.ext.zhuiju.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuthState
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktConfig
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSync
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktSyncStatus
import com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktUser
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.settings.SettingsBlock
import com.github.tvbox.osc.mobile.ui.settings.SettingsFootnote
import com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroup
import com.github.tvbox.osc.mobile.ui.settings.SettingsNotice
import com.github.tvbox.osc.mobile.ui.settings.SettingsPage
import com.github.tvbox.osc.mobile.ui.settings.SettingsRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsTextField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopAction
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TraktRed = Color(0xFFED1C24)

/**
 * 设置 → 追更与剧评：Trakt 账号（连接 / 同步 / 断开）、Trakt 中转地址。
 * 视觉和设置页其他二级页同一套分组卡片；宽屏时分组自动排成左右两栏（SettingsPage 的 columns 版式）。
 */
@Composable
fun ZhuijuSettingsScreen(onBack: () -> Unit) {
    val auth by TraktAuth.state.collectAsStateWithLifecycle()
    val sync by TraktSync.status.collectAsStateWithLifecycle()
    var confirmDisconnect by remember { mutableStateOf(false) }
    var editProxy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(auth is TraktAuthState.Connected) {
        if (auth is TraktAuthState.Connected) {
            TraktSync.requestSync()
            runCatching { TraktAuth.fetchUser() }
        }
    }

    SettingsPage(title = "追更与剧评", onBack = onBack) {
        TraktGroup(auth, sync, onDisconnect = { confirmDisconnect = true })
        SettingsGroup("网络") {
            SettingsRow(
                title = "Trakt 中转地址",
                icon = Icons.Rounded.Dns,
                iconColor = SettingsTint.Slate,
                value = TraktConfig.apiProxy.takeIf { it.isNotBlank() }?.let { Uri.parse(it).host ?: it } ?: "直连",
                divider = false,
                onClick = { editProxy = true },
            )
        }
    }

    if (confirmDisconnect) {
        SettingsFormDialog(
            icon = Icons.Rounded.LinkOff,
            iconColor = SettingsTint.Red,
            title = "断开 Trakt？",
            confirmText = "断开",
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                confirmDisconnect = false
                scope.launch { TraktAuth.disconnect() }
            },
        ) {
            Text(
                "本机的追更会保留，Trakt 上的数据不受影响。",
                fontSize = 14.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (editProxy) ProxyDialog(onDismiss = { editProxy = false })
}

// ---------------------------------------------------------------- Trakt

@Composable
private fun TraktGroup(auth: TraktAuthState, sync: TraktSyncStatus, onDisconnect: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    fun pasteLink() {
        if (!TraktAuth.completeFromLink(clipboard.getText()?.text)) {
            Toast.makeText(context, "剪贴板里没有本次登录的有效授权链接", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsGroup(
        "Trakt",
        footer = if (auth is TraktAuthState.Connected) null else "追更和看到哪一集以 Trakt 为准，所有设备保持一致。",
    ) {
        Column(Modifier.animateContentSize()) {
            AccountHeader(auth, onConnect = { TraktAuth.startBrowserLogin(context) })
            when (auth) {
                TraktAuthState.Disconnected, is TraktAuthState.Failed -> {
                    SettingsRow(
                        title = "用设备码连接",
                        icon = Icons.Rounded.Devices,
                        iconColor = SettingsTint.Indigo,
                        subtitle = "在其他设备的浏览器里输入代码",
                        divider = false,
                        onClick = TraktAuth::startDeviceLogin,
                    )
                }

                is TraktAuthState.AwaitingBrowser -> {
                    SettingsRow(
                        title = "粘贴授权链接",
                        icon = Icons.Rounded.ContentPaste,
                        iconColor = SettingsTint.Blue,
                        subtitle = "浏览器没有自动跳回时用",
                        onClick = ::pasteLink,
                    )
                    SettingsRow(title = "改用设备码", icon = Icons.Rounded.Devices, iconColor = SettingsTint.Indigo, onClick = TraktAuth::startDeviceLogin)
                    CancelRow()
                }

                is TraktAuthState.DeviceCode -> {
                    DeviceCodeBlock(
                        auth,
                        onCopy = {
                            clipboard.setText(AnnotatedString(auth.userCode))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        },
                        onOpen = { openUrl(context, auth.verificationUrl) },
                    )
                    CancelRow()
                }

                TraktAuthState.Exchanging -> Unit

                is TraktAuthState.Connected -> {
                    SettingsRow(
                        title = "立即同步",
                        icon = Icons.Rounded.Sync,
                        iconColor = SettingsTint.Green,
                        value = syncText(sync),
                        enabled = !sync.running,
                        onClick = {
                            scope.launch {
                                val error = TraktSync.syncNow()
                                Toast.makeText(context, error ?: "已同步", Toast.LENGTH_SHORT).show()
                            }
                        },
                        trailing = if (sync.running) {
                            { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = settingsAccent()) }
                        } else null,
                    )
                    if (sync.localOnly > 0 && !sync.running) {
                        SettingsRow(
                            title = "上传本机追更",
                            icon = Icons.Rounded.CloudUpload,
                            iconColor = SettingsTint.Blue,
                            value = "${sync.localOnly} 部",
                            onClick = TraktSync::uploadLocalOnly,
                        )
                    }
                    SettingsRow(
                        title = "断开连接",
                        icon = Icons.Rounded.LinkOff,
                        iconColor = SettingsTint.Red,
                        titleColor = MaterialTheme.colorScheme.error,
                        divider = false,
                        onClick = onDisconnect,
                    )
                }
            }
        }
    }
    (auth as? TraktAuthState.Failed)?.let { SettingsNotice(it.message, Modifier.padding(top = 10.dp)) }
    if (auth is TraktAuthState.Connected && sync.blocked > 0) {
        var discard by remember { mutableStateOf(false) }
        SettingsNotice(sync.error ?: "有 ${sync.blocked} 项没能同步", Modifier.padding(top = 10.dp), action = "重试", onAction = TraktSync::retryBlocked)
        SettingsTopAction("放弃待处理操作", onClick = { discard = true })
        if (discard) SettingsFormDialog(
            icon = Icons.Rounded.Sync, iconColor = SettingsTint.Red, title = "放弃待处理操作？",
            subtitle = "不再向 Trakt 重放这 ${sync.blocked} 项操作；随后按远端实际状态刷新。", confirmText = "放弃",
            onDismiss = { discard = false }, onConfirm = { discard = false; TraktSync.discardBlocked() },
        ) { }
    } else if (auth is TraktAuthState.Connected && sync.error != null) {
        SettingsNotice(sync.error, Modifier.padding(top = 10.dp))
    }
}

/** 账号头：头像 + 名字 + 一句状态；未连接时右侧是「连接」按钮 */
@Composable
private fun AccountHeader(auth: TraktAuthState, onConnect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val user = (auth as? TraktAuthState.Connected)?.user
    val (title, subtitle) = when (auth) {
        is TraktAuthState.Connected -> (user?.displayName?.takeIf { it.isNotBlank() } ?: "Trakt") to
            listOfNotNull(user?.username?.takeIf { it.isNotBlank() }?.let { "@$it" }, if (user?.vip == true) "VIP" else null).joinToString(" · ").ifEmpty { "已连接" }
        is TraktAuthState.AwaitingBrowser -> "等待授权" to "在浏览器里登录 Trakt 并点「允许」"
        is TraktAuthState.DeviceCode -> "设备码授权" to "在任意设备上打开下面的网址"
        TraktAuthState.Exchanging -> "正在连接…" to "马上就好"
        else -> "Trakt" to "未连接"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(user, 46.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 13.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (auth) {
            TraktAuthState.Disconnected, is TraktAuthState.Failed -> {
                Spacer(Modifier.width(12.dp))
                Text(
                    "连接",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TraktRed)
                        .clickable(onClick = onConnect)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            is TraktAuthState.AwaitingBrowser, TraktAuthState.Exchanging -> {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = settingsAccent())
            }
            else -> Unit
        }
    }
}

/**
 * 头像：底下先画 Trakt 红底 + 名字首字（未连接时是 Trakt 的圆环勾），头像图片加载成功才盖上去，
 * 没有头像、或图片被墙加载不出来时都不会只剩一个红圆。
 */
@Composable
private fun Avatar(user: TraktUser?, size: Dp) {
    val avatar = user?.avatar
    val initial = user?.displayName?.trim()?.firstOrNull()?.uppercaseChar()?.toString()
    Box(Modifier.size(size).clip(CircleShape).background(TraktRed), contentAlignment = Alignment.Center) {
        if (initial != null) {
            Text(initial, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold, color = Color.White)
        } else {
            Box(Modifier.size(size * 0.56f).border(2.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(size * 0.34f))
            }
        }
        if (!avatar.isNullOrBlank()) {
            AsyncImage(
                model = rememberPicModel(avatar),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        }
    }
}

/** 设备码：大号代码 + 网址 + 复制 / 打开，倒计时，过期 TraktAuth 会自动换新码 */
@Composable
private fun DeviceCodeBlock(device: TraktAuthState.DeviceCode, onCopy: () -> Unit, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(device.userCode) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val left = ((device.expiresAt - now) / 1000).coerceAtLeast(0)
    SettingsBlock(divider = true) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                device.userCode,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 6.sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${device.verificationUrl.removePrefix("https://")} · ${left / 60}:${"%02d".format(left % 60)} 后过期",
                fontSize = 12.5.sp,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsTopAction("复制代码", onClick = onCopy)
                SettingsTopAction("打开网页", onClick = onOpen)
            }
        }
    }
}

@Composable
private fun CancelRow() {
    SettingsRow(
        title = "取消",
        titleColor = MaterialTheme.colorScheme.onSurfaceVariant,
        divider = false,
        onClick = TraktAuth::cancelLogin,
    )
}

private fun syncText(sync: TraktSyncStatus): String = when {
    sync.running -> "同步中"
    sync.blocked > 0 || sync.error != null -> "同步失败"
    sync.pending > 0 -> "待同步 ${sync.pending} 项"
    sync.lastSyncAt != null -> relativeTime(sync.lastSyncAt)
    else -> ""
}

private fun relativeTime(at: Long): String {
    val diff = System.currentTimeMillis() - at
    return when {
        diff < 60_000 -> "刚刚同步"
        diff < 3600_000 -> "${diff / 60_000} 分钟前"
        diff < 24 * 3600_000 -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
        else -> SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(at))
    }
}

// ---------------------------------------------------------------- 中转

@Composable
private fun ProxyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var value by remember { mutableStateOf(TraktConfig.apiProxy) }
    SettingsFormDialog(
        icon = Icons.Rounded.Dns,
        iconColor = SettingsTint.Slate,
        title = "Trakt 中转地址",
        subtitle = "留空直连 Trakt。中转会接收账号令牌，仅填写你信任的 HTTPS 地址。",
        confirmText = "保存",
        onDismiss = onDismiss,
        onConfirm = {
            val text = TraktConfig.normalizeProxy(value)
            if (text == null) {
                Toast.makeText(context, "请输入 HTTPS 中转地址；仅本机回环地址支持 HTTP", Toast.LENGTH_SHORT).show()
            } else {
                TraktConfig.apiProxy = text
                onDismiss()
            }
        },
    ) {
        SettingsTextField(
            value = value,
            onValueChange = { value = it },
            placeholder = TraktConfig.API_BASE,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(context, "没有找到浏览器", Toast.LENGTH_SHORT).show() }
}
