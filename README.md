# Kino 插件市场源

Kino 2.0.0 本体与 23 个配套插件的官方 JSON 市场源（新正式签名基线）。

- 市场源地址：https://raw.githubusercontent.com/Aouky7/kino-market/main/catalog.json
- 下载线路（可选）：https://gh-proxy.com/ 或 https://gh-proxy.org/
- 配套本体库：`Aouky7/kino`（发布分支 `main`）
- 安装包：`packages/` 目录（含本体 APK 与 23 个插件包，覆盖 arm64-v8a / armeabi-v7a；MPV 仅 arm64-v8a）
- 说明：`newkey` 分支为历史过渡地址，保持同步可用；后续正式更新统一发布在本 `main` 分支。

安装前由本体自动校验插件签名、`guardSha256` 与 `sha256`。
