package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import com.orhanobut.hawk.Hawk

/**
 * Trakt 接入参数。
 *
 * Koreplay 在 developer.trakt.tv 注册的是 PKCE 应用：只有 Client ID（本身就是公开的，会出现在授权链接里），
 * 没有 Client Secret，包里不放任何密钥。用户可以在「Trakt 账号 → 高级」换成自己注册的应用，
 * 那个应用的 Redirect URI 也要填 [REDIRECT_URI]。
 *
 * Fork / 二次分发须知：[DEFAULT_CLIENT_ID] 与 [REDIRECT_URI] 属于 Koreplay 官方应用，只供官方发行版使用。
 * 自行编译并分发给他人的版本，必须到 https://trakt.tv/oauth/applications 注册自己的应用并替换这两项，
 * 同时修改 OAuthCallbackLinks、AndroidManifest 的 App Link、网站回调页与 assetlinks.json。
 * 完整清单见 README「替换为自己的 Trakt 应用」。
 */
object TraktConfig {

    /** 已获批的 Production 应用；不要替换成 Development 应用的 Client ID。 */
    const val DEFAULT_CLIENT_ID = "3OWylGMIcUjtlc-Ho8m1T4wUH3ySLcgPT3aLHsIkXn0"

    /** 正式版通过已验证的 HTTPS App Link 接收；静态回调页为旧版和开发版提供返回入口。 */
    const val REDIRECT_URI = "https://ingriddaleusag-dotcom.github.io/Koreplay-site/trakt/callback/"

    /** 浏览器授权页所在的域名 */
    const val AUTH_BASE = "https://auth.trakt.tv"

    const val API_BASE = "https://api.trakt.tv"

    const val USER_AGENT = "Koreplay/1.0 (Android)"

    private const val KEY_CLIENT_ID = "trakt_client_id"
    private const val KEY_API_PROXY = "trakt_api_proxy"

    /** 用户自己的 Client ID，空 = 用内置的 */
    var customClientId: String
        get() = Hawk.get(KEY_CLIENT_ID, "").trim()
        set(value) {
            val text = value.trim()
            if (text.isEmpty()) Hawk.delete(KEY_CLIENT_ID) else Hawk.put(KEY_CLIENT_ID, text)
        }

    val clientId: String get() = customClientId.ifEmpty { DEFAULT_CLIENT_ID }

    /** API 中转地址（国内直连不稳时填自己的反代），空 = 直连 api.trakt.tv */
    var apiProxy: String
        get() = Hawk.get(KEY_API_PROXY, "").trim()
        set(value) {
            val text = value.trim().trimEnd('/')
            if (text.isEmpty()) Hawk.delete(KEY_API_PROXY) else Hawk.put(KEY_API_PROXY, text)
        }

    /** A remote relay sees bearer and refresh tokens. Fail closed for old unsafe saved URLs
     * too; allow plain HTTP only for an explicitly local loopback relay. */
    internal fun normalizeProxy(raw: String): String? {
        val text = raw.trim().trimEnd('/')
        if (text.isEmpty()) return if (raw.isBlank()) "" else null
        val uri = runCatching { java.net.URI(text) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.rawUserInfo != null || uri.rawFragment != null || uri.rawQuery != null ||
            (uri.port != -1 && uri.port !in 1..65535)) return null
        val loopback = host in setOf("localhost", "127.0.0.1", "[::1]", "::1")
        return text.takeIf { uri.scheme.equals("https", true) || (loopback && uri.scheme.equals("http", true)) }
    }

    val apiBase: String get() = normalizeProxy(apiProxy)?.ifEmpty { API_BASE }
        ?: throw TraktException(0, "Trakt 中转需使用可信的 HTTPS 地址；未发送账号令牌")
}
