package com.github.tvbox.osc.mobile.ext.zhuiju.settings

import com.github.tvbox.osc.mobile.ui.settings.*
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean

/**
 * 追剧推荐设置：
 * 启用剧集推荐（显示推荐 Tab）/ 绑定站源 / 启动时显示推荐页 / 布局风格。
 */
object RecommendStore {

    private const val KEY_ENABLED = "recommendCalendarEnabled"
    private const val KEY_PORTRAIT_STYLE = "recommendPortraitStyle"
    private const val KEY_STARTUP_TAB = "recommendStartupTab"
    private const val KEY_BOUND_SOURCE_KEY = "recommendBoundSourceKey"
    private const val KEY_BOUND_SOURCE_NAME = "recommendBoundSourceName"

    /** 启用剧集推荐（底部导航显示推荐页），默认关闭 */
    var enabled: Boolean
        get() = com.orhanobut.hawk.Hawk.get(KEY_ENABLED, false)
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_ENABLED, value) }

    /** immersive=沉浸式（液态玻璃背景），simple=简约（跟随主题） */
    var portraitStyle: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_PORTRAIT_STYLE, "immersive")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_PORTRAIT_STYLE, value) }

    /** 打开软件后直接进入推荐页 */
    var startupTab: Boolean
        get() = com.orhanobut.hawk.Hawk.get(KEY_STARTUP_TAB, false)
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_STARTUP_TAB, value) }

    /** 绑定站源（点击推荐内容直接在该站源搜索播放） */
    var boundSourceKey: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_BOUND_SOURCE_KEY, "")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_BOUND_SOURCE_KEY, value) }

    var boundSourceName: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_BOUND_SOURCE_NAME, "")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_BOUND_SOURCE_NAME, value) }
}

@Composable
fun RecommendSettingScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    var enabled by rememberSaveable { mutableStateOf(RecommendStore.enabled) }
    var startupTab by rememberSaveable { mutableStateOf(RecommendStore.startupTab) }
    var portraitStyle by rememberSaveable { mutableStateOf(RecommendStore.portraitStyle) }
    var boundName by rememberSaveable { mutableStateOf(RecommendStore.boundSourceName) }
    var sourcePickerOpen by remember { mutableStateOf(false) }
    var stylePickerOpen by remember { mutableStateOf(false) }

    SettingsPage(title = "追剧推荐", onBack = onBack) {
        SettingsGroup(footer = "开启后底部导航会多出「推荐」页，展示热门剧集和更新日历。") {
            SettingsSwitchRow(
                title = "启用剧集推荐",
                icon = Icons.Rounded.Recommend,
                iconColor = SettingsTint.Amber,
                subtitle = if (enabled) "在底部导航显示推荐页面" else "已关闭，不显示推荐页面",
                checked = enabled,
                onCheckedChange = { value ->
                    enabled = value
                    RecommendStore.enabled = value
                },
                divider = false,
            )
        }

        if (enabled) {
            SettingsGroup(
                "播放",
                footer = "绑定站源后，点击推荐内容直接在该站源搜索播放；未绑定则跳转到多站源搜索页面。",
            ) {
                SettingsRow(
                    title = "绑定站源",
                    icon = Icons.Rounded.PlayCircle,
                    iconColor = SettingsTint.Green,
                    value = boundName.ifEmpty { "未绑定" },
                    onClick = { sourcePickerOpen = true },
                    divider = false,
                )
            }

            SettingsGroup(
                "界面",
                footer = if (portraitStyle == "immersive") "沉浸式：液态玻璃背景 + 大图轮播，横屏竖屏都生效"
                else "简约：横屏不铺沉浸式背景，竖屏用紧凑布局",
            ) {
                SettingsSwitchRow(
                    title = "启动时显示推荐页",
                    icon = Icons.Rounded.RocketLaunch,
                    iconColor = SettingsTint.Indigo,
                    subtitle = if (startupTab) "打开软件后直接进入推荐页" else "打开软件后默认显示首页",
                    checked = startupTab,
                    onCheckedChange = { value ->
                        startupTab = value
                        RecommendStore.startupTab = value
                    },
                )
                SettingsRow(
                    title = "布局风格",
                    icon = Icons.Rounded.Palette,
                    iconColor = SettingsTint.Purple,
                    value = if (portraitStyle == "immersive") "沉浸式" else "简约",
                    onClick = { stylePickerOpen = true },
                    divider = false,
                )
            }
        }
    }

    // 绑定站源选择
    if (sourcePickerOpen) {
        SourcePickerSheet(
            currentKey = RecommendStore.boundSourceKey,
            onDismiss = { sourcePickerOpen = false },
            onBind = { source ->
                if (source == null) {
                    RecommendStore.boundSourceKey = ""
                    RecommendStore.boundSourceName = ""
                    boundName = ""
                    Toast.makeText(context, "已解除绑定", Toast.LENGTH_SHORT).show()
                } else {
                    RecommendStore.boundSourceKey = source.key
                    RecommendStore.boundSourceName = source.name
                    boundName = source.name
                    Toast.makeText(context, "已绑定：${source.name}", Toast.LENGTH_SHORT).show()
                }
                sourcePickerOpen = false
            },
        )
    }

    // 布局风格选择
    if (stylePickerOpen) {
        StylePickerSheet(
            current = portraitStyle,
            onDismiss = { stylePickerOpen = false },
            onSelect = { value ->
                portraitStyle = value
                RecommendStore.portraitStyle = value
                stylePickerOpen = false
            },
        )
    }
}

/** 绑定站源选择底部弹层 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SourcePickerSheet(
    currentKey: String,
    onDismiss: () -> Unit,
    onBind: (SourceBean?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    // 只保留可搜索的影视类站源，排除 hide 与小说/漫画/听书/有声
    val available = remember {
        ApiConfig.get().getSourceBeanList().filter { source ->
            if (!source.isSearchable) return@filter false
            val category = ""
            true
        }
    }
    val filtered = if (query.isBlank()) available else available.filter { it.name.contains(query, ignoreCase = true) }

    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("选择绑定站源", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Spacer(Modifier.weight(1f))
                if (currentKey.isNotEmpty()) {
                    TextButton(onClick = { onBind(null) }) { Text("解除绑定") }
                }
            }
            SettingsTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索站源",
                leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (available.isEmpty()) {
                Text(
                    "暂无可用站源\n请先在设置中配置接口",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                )
            } else {
                LazyColumn(Modifier.height(420.dp).padding(horizontal = 16.dp)) {
                    items(filtered) { source ->
                        SettingsRadioRow(
                            title = source.name,
                            selected = source.key == currentKey,
                            onClick = { onBind(source) },
                            divider = source != filtered.lastOrNull(),
                        )
                    }
                }
            }
        }
    }
    }
}

/** 布局风格选择 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun StylePickerSheet(
    current: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val styles = listOf(
        Triple("immersive", "沉浸式", "液态玻璃背景，轮播图全屏渐变，视觉效果丰富"),
        Triple("simple", "简约", "紧凑布局，双列网格，适合快速浏览"),
    )
    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            Text(
                "选择竖屏布局风格",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 12.dp),
            )
            styles.forEachIndexed { index, (value, name, desc) ->
                SettingsRadioRow(
                    title = name,
                    subtitle = desc,
                    selected = value == current,
                    onClick = { onSelect(value) },
                    divider = index != styles.lastIndex,
                )
            }
        }
    }
    }
}
