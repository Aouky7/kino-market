# Kino 插件源码目录（`plugins-src/`）

本目录存放可直接接入 Kino 本体编译封包的插件源码。**新增或修改这里的扩展插件，不需要改动 `Aouky7/kino` 本体仓库的任何源码。**

## 目录结构

```text
plugins-src/
  ext/                        # 扩展（MobileExtension）插件源码，每个子目录对应一个插件 id
    download/                 # 离线下载插件（id=download）
    zhuiju/                   # 追剧插件（id=zhuiju）
    nodeprojects/             # Node 项目管理器（id=nodeprojects）
    demo/                     # 计算器示例插件（id=demo）
  player-mpv/                 # MPV 播放器 Java 适配层源码（包名 com.koreplay.player.mpv 与 is.xyz.mpv）
  templates/hello/            # 新扩展插件起步模板（不参与编译，复制进 ext/ 后改 id 使用）
```

`ext/` 下每个插件目录都必须包含 `plugin.properties`（封包脚本会读取并写入签名清单，缺标题会直接构建失败），不要往 `ext/` 直接放非插件子目录。

## 本体如何编译这里的源码

本体工程（`kino`）与插件市场工程（`kino-market`）并排克隆（默认目录名分别为 `kino` 和 `kino-market`）：

```bash
git clone git@github.com:Aouky7/kino.git
git clone git@github.com:Aouky7/kino-market.git
cd kino
./tools/kino/sync-market-plugins.sh   # 可选：自动克隆或更新旁边/指定目录的 kino-market
./gradlew :app-mobile:assembleUniversalRelease
```

也可以手动指定源码位置（优先级：`-P` 参数 > 环境变量 > 默认 `../kino-market/plugins-src`）：

- Gradle 参数：`-PkinoMarketPluginsDir=/path/to/kino-market/plugins-src`
- 环境变量：`KINO_MARKET_PLUGINS_DIR=/path/to/kino-market/plugins-src`

注意：本工程当前采用**“统一 R8 编译后按包名切分封包”**机制。插件代码所在源码目录可以放在本库，但最终生成 `.koreplugin` 时仍由本体工程的 `SealMobileApk` 完成切片、绑定宿主 `guardSha256` 与签名密钥加密，因此封包动作在本体工程中执行，产物自动发布到 `kino-market/packages/` 与 `catalog.json`。插件版本号统一在 `kino/tools/plugin-api/versions.json` 中递增。

## 新增一个扩展插件（免改本体、免改 UI 插件）

1. 在 `plugins-src/ext/` 下新建目录，id 规则为小写字母开头、仅含小写字母与数字（如 `mytool`）：`plugins-src/ext/mytool/`。
2. 写 `plugin.properties`（`UTF-8`）：

```properties
title=我的小工具
description=一句话说明这个扩展做什么
requires=
capabilities=mytool.entry
```

   - `requires`：可选，依赖的其他插件 id，逗号分隔（如依赖界面能力写 `ui`）。
   - `capabilities`：能力标识，用于权限/门禁声明。
3. 包名必须为 `com.github.tvbox.osc.mobile.ext.<你的id>`，并包含无参构造的入口类 `PluginEntry`（宿主固定按 `com.github.tvbox.osc.mobile.ext.<id>.PluginEntry` 反射加载，ProGuard 已对 `ext.*.PluginEntry` 全局保留）。

示例（与 `templates/hello/PluginEntry.kt` 相同思路）：

```kotlin
package com.github.tvbox.osc.mobile.ext.mytool

import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension

class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        // 在这里往 registry 注册入口
    }
}
```

4. 在 `kino/tools/plugin-api/versions.json` 的 `"extensions"` 中补一行版本声明（如 `"mytool": { "versions": { "arm64-v8a": "1.0.0", "armeabi-v7a": "1.0.0" } }`）。未声明 `abis` 时默认同时产出双 ABI 包。
5. 在本体工程跑契约检查与构建发布。`SealMobileApk` 的 `classCapability` 规则 `ext.<id>.* → <id>` 会自动把这个包的类归入你的插件，无需手改切分表。

## 接口（SDK）放开范围：13 个扩展点

所有扩展通过实现 `MobileExtension.register(registry)` 向 `ExtensionRegistry` 注册，这些接口类（`com.github.tvbox.osc.mobile.extension.**`）固定留在本体宿主中并受 ProGuard keep 保护：

| registry 方法 | 作用 | 典型场景 |
| --- | --- | --- |
| `navTab(NavTab)` | 新增底部主导航 Tab 页面（Compose 页面） | `demo` 的计算器主页面 |
| `settingsEntry(SettingsEntry)` | 设置页新增入口卡片 | 插件自身配置页入口 |
| `page(ExtensionPage)` | 注册可通过 id 跳转的独立页面（配合 `ExtensionNavigator.openPage`） | 插件内部多级页面 |
| `detailTab(DetailTab)` | 影片详情页新增 Tab 面板 | 剧照、影评、下载列表、推荐合集（`zhuiju`） |
| `tmdbAction(TmdbAction)` | TMDB 详情弹窗新增动作按钮 | 跳转到插件内的相关数据页 |
| `playerMenu(PlayerMenuAction)` | 播放器菜单新增操作项 | `download` 的“下载”菜单按钮 |
| `onPlaybackStart(hook)` | 开始播放回调，拿到 `PlaybackItem` | 播放时刷新下载直链、记录历史 |
| `playbackListener(PlaybackListener)` | 播放进度/状态持续回调 | 更新播放进度显示或自动化任务 |
| `playSource(provider)` | 提供优先播放源偏好 | 自定义数据源优先路由 |
| `doubanDataSource(source)` | 提供豆瓣数据源实现 | 替换搜索/详情/预告片来源 |
| `deepLink(handler)` | 处理 `koreplay://` 外部跳转链接 | 外部脚本/网页一键唤起插件 |
| `onAppStart(hook)` | App 启动时执行插件初始化钩子 | 注册后台监听、恢复任务 |

**完全独立、不依赖本体源码工程的外部开发方式**：对于 Node 项目类扩展，本体还内置了 SDK 导出器：

```bash
./gradlew :app-mobile:assembleUniversalRelease :app-mobile:exportNodeProjectsSdk
```

默认导出到 `kino/dist/nodeprojects-sdk/`（也可放在 `kino-market` 下分发）。它只含公开接口的 `compileOnly` 二进制、接口契约表与独立编译封包脚本，**不含本体源码和签名私钥**；开发者可离线编译出待签发扩展包，再由持有正式密钥的一方签发上架。详见本体 `tools/nodeprojects-sdk/README.md`。
