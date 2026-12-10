package com.omvapp.android

import android.annotation.SuppressLint
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 在原生层调用 OMV 的 JSON-RPC 接口完成登录：
 *   POST {server}/rpc.php  {"service":"Session","method":"login","params":{"username":..,"password":..}}
 * 成功后服务器返回 Set-Cookie（OPENMEDIAVAULT-SESSIONID 等），由调用方写入 WebView 的 CookieManager。
 */
object OmvAuth {

    sealed class Result {
        data class Success(
            val username: String,
            /** permissions 对象的 JSON 字符串，例如 {"role":"admin"} */
            val permissionsJson: String,
            /** 原始 Set-Cookie 头 */
            val cookies: List<String>,
        ) : Result()

        data class Failure(val message: String) : Result()
    }

    fun login(server: Server, username: String, password: String, userAgent: String? = null): Result {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(server.url.trimEnd('/') + "/rpc.php")
            conn = (url.openConnection() as HttpURLConnection).apply {
                if (this is HttpsURLConnection && server.trustSelfSigned) {
                    sslSocketFactory = trustAllFactory
                    hostnameVerifier = trustAllHostnameVerifier
                }
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 20_000
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                // OMV 服务端（如 download.php）会校验会话与 User-Agent 是否一致，
                // 必须使用与 WebView 完全相同的 User-Agent 登录，否则加载图表等接口会返回 401 并销毁会话。
                if (!userAgent.isNullOrBlank()) {
                    setRequestProperty("User-Agent", userAgent)
                }
            }

            val body = JSONObject().apply {
                put("service", "Session")
                put("method", "login")
                put("params", JSONObject().apply {
                    put("username", username)
                    put("password", password)
                })
                put("options", JSONObject.NULL)
            }.toString()
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val cookies = conn.headerFields.entries
                .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }

            val json = try { JSONObject(text) } catch (e: Exception) { null }
                ?: return Result.Failure("HTTP $code")

            val err = json.optJSONObject("error")
            if (err != null) {
                return Result.Failure(err.optString("message").ifBlank { "HTTP $code" })
            }
            val resp = json.optJSONObject("response")
                ?: return Result.Failure("HTTP $code")
            val authenticated = resp.optString("status") == "authenticated" || resp.optBoolean("authenticated", false)
            if (!authenticated) return Result.Failure("Authentication failed")

            Result.Success(
                username = resp.optString("username", username),
                permissionsJson = (resp.optJSONObject("permissions") ?: JSONObject()).toString(),
                cookies = cookies,
            )
        } catch (e: Exception) {
            Result.Failure(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    /** 仅在用户为该服务器勾选“信任自签名证书”时使用。 */
    internal val trustAllHostnameVerifier: HostnameVerifier = HostnameVerifier { _, _ -> true }

    internal val trustAllFactory: SSLSocketFactory by lazy {
        createTrustAllFactory()
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun createTrustAllFactory(): SSLSocketFactory {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), SecureRandom()) }.socketFactory
    }
}
