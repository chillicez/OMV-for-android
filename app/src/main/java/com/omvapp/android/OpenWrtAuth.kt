package com.omvapp.android

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/**
 * OpenWrt LuCI 登录校验与登出辅助类（用于服务器编辑页“测试登录”以及退出时吊销会话）。
 * 实际 WebView 自动登录直接通过 web.postUrl("/cgi-bin/luci", ...) 提交，确保 HttpOnly/SameSite Cookie 正确落盘。
 */
object OpenWrtAuth {

    fun testLogin(server: Server, username: String, password: String, userAgent: String? = null): OmvAuth.Result {
        var conn: HttpURLConnection? = null
        return try {
            val base = server.url.trimEnd('/')
            val url = URL("$base/cgi-bin/luci")
            conn = (url.openConnection() as HttpURLConnection).apply {
                if (this is HttpsURLConnection && server.trustSelfSigned) {
                    sslSocketFactory = OmvAuth.trustAllFactory
                    hostnameVerifier = OmvAuth.trustAllHostnameVerifier
                }
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
            }
            val body = "luci_username=" + URLEncoder.encode(username, "UTF-8") +
                "&luci_password=" + URLEncoder.encode(password, "UTF-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val cookies = conn.headerFields.entries
                .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }
            val hasSysAuth = cookies.any { it.contains("sysauth", ignoreCase = true) }

            when {
                code in 300..399 && hasSysAuth -> OmvAuth.Result.Success(username, "{}", cookies)
                code == 403 -> OmvAuth.Result.Failure("用户名或密码错误 (HTTP 403)")
                code in 200..299 && hasSysAuth -> OmvAuth.Result.Success(username, "{}", cookies)
                else -> OmvAuth.Result.Failure("HTTP $code")
            }
        } catch (e: Exception) {
            OmvAuth.Result.Failure(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    fun logoutAsync(logoutUrl: String, trustSelfSigned: Boolean, cookie: String?, userAgent: String? = null) {
        Thread {
            var conn: HttpURLConnection? = null
            try {
                // M5: 先尝试 GET，若新版 LuCI 返回 405 则补发一次空 POST
                conn = openLogoutConn(logoutUrl, "GET", trustSelfSigned, cookie, userAgent)
                val code = conn.responseCode
                if (code == 405) {
                    conn.disconnect()
                    conn = openLogoutConn(logoutUrl, "POST", trustSelfSigned, cookie, userAgent)
                    conn.doOutput = true
                    conn.outputStream.use { it.write(ByteArray(0)) }
                    conn.responseCode
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    private fun openLogoutConn(
        logoutUrl: String,
        method: String,
        trustSelfSigned: Boolean,
        cookie: String?,
        userAgent: String?
    ): HttpURLConnection = (URL(logoutUrl).openConnection() as HttpURLConnection).apply {
        if (this is HttpsURLConnection && trustSelfSigned) {
            sslSocketFactory = OmvAuth.trustAllFactory
            hostnameVerifier = OmvAuth.trustAllHostnameVerifier
        }
        requestMethod = method
        instanceFollowRedirects = false
        connectTimeout = 4_000
        readTimeout = 4_000
        if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
        if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
    }
}
