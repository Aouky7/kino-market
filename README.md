# Kino 测试插件市场（MPV 1.1.10 修复验证）

本分支 `test/mpv-1.1.10` 是**测试签名**的 Kino 2.0.0 与配套插件，用于验证 MPV 插件 1.1.10 的修复。

- 市场源地址：`https://raw.githubusercontent.com/Aouky7/kino-market/test/mpv-1.1.10/catalog.json`
- 测试签名证书 SHA-256：`8e95cba758e174a7a55f10db914f24cd2eec303955a57e8af196ddd0974183e9`（新生成的测试证书，非正式签名）
- 测试包名：`com.koreplay.owntest`（可与正式版 Kino 共存，需单独安装测试版宿主）
- 安装包：`packages/`（测试宿主 APK + 12 个 arm64-v8a 插件；MPV 为 1.1.10）
- 修复内容：kino 本体 ProGuard 增加 `com.koreplay.player.mpv.**` 与 `is.xyz.mpv.**` 的 keep 规则；MPV 插件 dex 从 2,140 字节恢复为 85,084 字节，包含 MpvPlayerFactory、MpvPlayer 全部方法、MPVLib 回调与 resolveCencKey。
- 正式版（main 分支）仍为正式签名包，不受本分支影响。
