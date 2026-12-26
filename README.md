# Kino 插件市场源（新正式签名分支）

Kino 2.0.0 本体与 23 个配套插件的 JSON 市场源。本分支为新正式 keystore 全套重打基线（原签名私钥已丢失，原 `main` 分支旧签名包已不再与新版本体互通）。

- 市场源地址：https://raw.githubusercontent.com/Aouky7/kino-market/newkey/catalog.json
- 下载线路（可选）：https://gh-proxy.com/ 或 https://gh-proxy.org/
- 正式签名证书 SHA-256：`1623272726b05c8e023039438924533582c2cb51f26b31bc84a4d75d225f045e`
- 包名：`com.koreplay.ownapp`，应用名：`Kino`，MPV 插件版本：`1.1.10`（含适配类 keep 修复）
- 安装包：`packages/` 目录，插件 `guardSha256` 与本分支本体严格一致

注意：新签名无法覆盖安装旧签名的 Kino，测试前请先卸载手机上的旧版（会清除旧版应用数据），再安装本体并从本市场源安装全部插件。
