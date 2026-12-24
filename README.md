# Kino 插件市场源

Kino 2.0.0 本体与 23 个配套插件的 JSON 市场源，供 Koreplay / Kino 的「插件市场 → 添加 JSON 市场源」使用。

- 市场源地址：https://raw.githubusercontent.com/Aouky7/kino-market/main/catalog.json
- 下载线路（可选）：https://gh-proxy.com/ 或 https://gh-proxy.org/
- 安装包：`packages/` 目录（与 Aouky7/kino 的 v2.0.0-kino 同一次构建、同一签名），另在 Release `v2.0.0-kino` 有备份

catalog.json 中每个插件都带与本体一致的 `guardSha256`、`minHostApi`/`maxHostApi` 与 `sha256`，安装前由 App 校验。
