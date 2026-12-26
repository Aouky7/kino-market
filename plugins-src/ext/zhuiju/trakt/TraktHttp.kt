package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Trakt 请求失败；[code] 为 HTTP 状态码，网络错误为 0 */
class TraktException(val code: Int, message: String) : Exception(message)

/**
 * Trakt HTTP：带齐必需请求头（trakt-api-key / trakt-api-version / User-Agent），
 * 401 刷新令牌后重放一次，429 按 Retry-After 等一次（不超过 10 秒），其余原样返回给调用方判断。
 */
internal object TraktHttp {

    private const val TAG = "Trakt"
    private val JSON: MediaType? = MediaType.parse("application/json; charset=utf-8")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Do not forward OAuth payloads on redirects or replay a history POST beneath the outbox.
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    class Response(val code: Int, val body: String, val pageCount: Int?) {
        val ok: Boolean get() = code in 200..299
        fun json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
        private fun payload(): Any? = try {
            val parser = org.json.JSONTokener(body)
            parser.nextValue().also { if (parser.nextClean() != 0.toChar()) invalidTraktData("JSON 后有多余内容") }
        } catch (_: org.json.JSONException) {
            invalidTraktData("无效的 JSON")
        }
        fun requiredJson(): JSONObject = payload() as? JSONObject ?: invalidTraktData("无效的 JSON 对象")
        fun array(): JSONArray = payload() as? JSONArray ?: invalidTraktData("无效的 JSON 列表")

        /** Trakt 错误体里的 error_description，没有就按状态码给一句人话 */
        fun message(): String {
            val described = runCatching { JSONObject(body).optString("error_description") }.getOrNull()
            return described?.takeIf { it.isNotBlank() } ?: describe(code)
        }
    }

    /**
     * [path] 以 / 开头，拼在 [TraktConfig.apiBase] 后面；[body] 为 JSONObject / JSONArray / null。
     * [auth] 为 true 时带用户令牌（没连接直接抛 401）。
     */
    suspend fun send(method: String, path: String, body: Any? = null, auth: Boolean = false): Response =
        withContext(Dispatchers.IO) {
            val url = TraktConfig.apiBase + path
            val session = coroutineContext[TraktSession]?.id ?: TraktAuth.sessionId
            fun guard() {
                coroutineContext.ensureActive()
                if (auth) TraktAuth.checkSession(session)
            }
            guard()
            var token: String? = null
            if (auth) token = TraktAuth.accessToken() ?: throw TraktException(401, "还没有连接 Trakt")
            guard()
            var response = execute(method, url, body, token)
            guard()
            if (auth && response.code == 401) {
                token = TraktAuth.refreshAfterUnauthorized(token) ?: throw TraktException(401, "Trakt 授权已失效，请重新连接")
                guard()
                response = execute(method, url, body, token)
                guard()
            }
            if (response.code == 429) {
                val wait = response.retryAfter ?: 2
                if (wait <= 10) {
                    delay(wait.coerceAtLeast(0) * 1000L)
                    guard()
                    response = execute(method, url, body, token)
                    guard()
                }
            }
            Response(response.code, response.body, response.pageCount)
        }

    /** 必须成功，否则抛 [TraktException] */
    suspend fun require(method: String, path: String, body: Any? = null, auth: Boolean = true): Response {
        val response = send(method, path, body, auth)
        if (!response.ok) throw TraktException(response.code, response.message())
        return response
    }

    private class Raw(val code: Int, val body: String, val retryAfter: Long?, val pageCount: Int?)

    private fun execute(method: String, url: String, body: Any?, token: String?): Raw {
        val payload = when (body) {
            null -> if (method == "GET") null else RequestBody.create(JSON, "")
            is JSONObject, is JSONArray -> RequestBody.create(JSON, body.toString())
            else -> RequestBody.create(JSON, body.toString())
        }
        val request = try { Request.Builder()
            .url(url)
            .method(method, payload)
            .header("Content-Type", "application/json")
            .header("User-Agent", TraktConfig.USER_AGENT)
            .header("trakt-api-key", TraktConfig.clientId)
            .header("trakt-api-version", "2")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build() } catch (_: IllegalArgumentException) {
            throw TraktException(0, "Trakt 中转地址无效，请检查地址配置")
        }
        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body()?.string().orEmpty()
                if (!response.isSuccessful) Log.w(TAG, "$method ${request.url().encodedPath()} → ${response.code()}")
                Raw(
                    code = response.code(),
                    body = text,
                    retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull(),
                    pageCount = response.header("X-Pagination-Page-Count")?.trim()?.toIntOrNull(),
                )
            }
        } catch (e: IOException) {
            Log.w(TAG, "$method 请求失败: ${e.javaClass.simpleName}")
            throw TraktException(0, "连不上 Trakt，检查网络，或在「Trakt 账号 → 高级」填写中转地址")
        }
    }

    fun describe(code: Int): String = when (code) {
        0 -> "连不上 Trakt，检查网络或中转地址"
        400 -> "请求格式不对"
        401 -> "Trakt 授权已失效，请重新连接"
        403 -> "Trakt 拒绝了这个请求（应用未授权或 Client ID 无效）"
        404 -> "Trakt 上找不到这个内容"
        409 -> "这项已经处理过了"
        420 -> "Trakt 账号的上限满了"
        423 -> "Trakt 账号被锁定，请到 trakt.tv 处理"
        426 -> "Trakt 要求升级 VIP 才能用这个功能"
        429 -> "请求太频繁，稍后再试"
        in 500..599 -> "Trakt 服务暂时不可用（$code），稍后再试"
        else -> "Trakt 返回了 $code"
    }
}
