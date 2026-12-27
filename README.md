# Kino 插件市场源

Kino 2.0.0 本体与 23 个配套插件的官方 JSON 市场源（新正式签名基线）。

- 市场源地址：https://raw.githubusercontent.com/Aouky7/kino-market/main/catalog.json
- 下载线路（可选）：https://gh-proxy.com/ 或 https://gh-proxy.org/
- 配套本体库：`Aouky7/kino`（发布分支 `main`）
- 安装包：`packages/` 目录（含本体 APK 与 23 个插件包，覆盖 arm64-v8a / armeabi-v7a；MPV 仅 arm64-v8a）
- 说明：`newkey` 分支为历史过渡地址，保持同步可用；后续正式更新统一发布在本 `main` 分支。

安装前由本体自动校验插件签名、`guardSha256` 与 `sha256`。

## 自动更新

`Aouky7/kino` 推送 `v*` tag 并发布 Release 后，会自动把新的 APK、插件包和 `catalog.json` 同步到本库 `main`，并推送同名 tag 触发本库 Release 自动更新（`.github/workflows/market-release.yml`）。`plugins-src/` 由本库维护，不会被覆盖。

## 插件源码目录

插件源码（4 个内置扩展 `ext/`、MPV Java 适配层 `player-mpv/`）自 2026-12-26 起维护在本库 `plugins-src/` 目录，附带插件接口说明与新扩展起步模板，见 `plugins-src/README.md`。编译封包时本体工程 `Aouky7/kino` 会自动读取该目录源码（默认读取并排的 `../kino-market/plugins-src`）。
