package com.omvapp.android

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * 主界面：全屏 WebView 显示 OMV 的 Workbench（移动端界面）。
 *
 * 登录流程：
 *  1. 原生层用保存的（解密后的）账户密码调用 rpc.php Session.login；
 *  2. 把返回的会话 Cookie 写入 WebView 的 CookieManager；
 *  3. 注册 document-start 脚本，在 OMV 页面脚本运行前写入 sessionStorage 的 username/permissions；
 *  4. 加载 OMV，页面直接进入仪表盘，不会出现登录页。
 * 会话过期（OMV 跳回 #/login）时自动重复上述流程。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private val MAIN_JS_REGEX = Regex(""".*/main(\.[a-f0-9]+)?\.js$""")
        private val ON_CLICK_PATCH_REGEX =
            Regex("""onClick\((\w+)\)\{\1\.children&&\1\.children\.length>0&&\(\1\.expanded=!\1\.expanded\),\1\.url&&this\.router\.navigate\(\[\1\.url\]\)\}""")
        private val CSS_RGB_REGEX = Regex("""rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)""")
        private val BAD_FILENAME_REGEX = Regex("""[\\/:*?"<>|]""")
        private const val MAIN_JS_PATCH_VERSION = "v1"
        private const val MAX_DISK_CACHE_FILES = 3
        private val ALLOWED_EXTERNAL_SCHEMES = setOf("http", "https", "mailto", "tel")
    }

    private data class MainJsCache(val url: String, val bytes: ByteArray)

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var web: WebView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var overlay: View
    private lateinit var overlayText: TextView
    private lateinit var overlayDetail: TextView
    private lateinit var spinner: View
    private lateinit var btnRetry: MaterialButton
    private lateinit var btnSwitch: MaterialButton
    private lateinit var btnWake: MaterialButton
    private lateinit var statusScrim: View
    private lateinit var root: View

    private val repo by lazy { ServerRepository.get(this) }
    private val io = Executors.newSingleThreadExecutor()
    private val dlExecutor = Executors.newSingleThreadExecutor()
    private val injectTemplate by lazy { assets.open("omv_inject.js").bufferedReader().use { it.readText() } }
    private val openWrtInjectTemplate by lazy { assets.open("openwrt_inject.js").bufferedReader().use { it.readText() } }

    private var openWrtLoginAttempts = 0
    private var lastOpenWrtLoginMs = 0L
    private var awaitingOpenWrtLogin = false
    private var pendingOpenWrtRetry: Runnable? = null
    private var cachedOpenWrtScript: String? = null
    private var lastCookieFlushMs = 0L
    @Volatile private var bridgeToken: String = ""

    private var server: Server? = null
    private var account: Account? = null
    /** 当前已加载的服务器/账户配置指纹，配置变化时重新登录。 */
    private var loadedKey: String? = null
    private var loginGen = 0
    private var loggingIn = false
    private var userLoggedOut = false
    private var waitingFirstPage = false
    private var lastValidFragment: String? = null
    private val reloginTimes = ArrayDeque<Long>()
    private var setupLaunched = false
    @Volatile private var canPullToRefresh = true
    @Volatile private var mainJsCache: MainJsCache? = null
    private val mainJsLock = Any()
    @Volatile private var webUserAgent: String = ""
    private val stopRefreshFallback = Runnable {
        if (!isDestroyed) swipeRefresh.isRefreshing = false
    }
    private var pendingWakeRunnable: Runnable? = null

    private var scriptHandler: ScriptHandler? = null
    private var currentScript: String? = null
    private var messageOrigin: String? = null
    private var legacyBridgeAdded = false

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
        fileCallback = null
    }

    private var lastBackPress = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)
        overlay = findViewById(R.id.overlay)
        overlayText = findViewById(R.id.overlayText)
        overlayDetail = findViewById(R.id.overlayDetail)
        spinner = findViewById(R.id.spinner)
        btnRetry = findViewById(R.id.btnRetry)
        btnSwitch = findViewById(R.id.btnSwitch)
        btnWake = findViewById(R.id.btnWake)
        statusScrim = findViewById(R.id.statusScrim)

        val content = findViewById<View>(R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            content.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            statusScrim.updateLayoutParams { height = bars.top }
            WindowInsetsCompat.CONSUMED
        }

        btnSwitch.setOnClickListener { showSwitcher() }
        btnWake.setOnClickListener { wakeAndLogin() }
        swipeRefresh.setColorSchemeResources(R.color.omv_blue)
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> !canPullToRefresh }
        swipeRefresh.setOnRefreshListener {
            swipeRefresh.removeCallbacks(stopRefreshFallback)
            swipeRefresh.postDelayed(stopRefreshFallback, 12_000)
            val s = server
            val frag = web.url?.let { Uri.parse(it).fragment }
            if (s != null && frag != null && (frag.startsWith("/503") || frag.startsWith("/404"))) {
                userLoggedOut = false
                reloginTimes.clear()
                val target = "/#" + (lastValidFragment ?: "/dashboard")
                web.loadUrl(s.url.trimEnd('/') + "/?_=" + System.currentTimeMillis() + target)
            } else {
                web.reload()
            }
        }
        setupWebView()
        webUserAgent = web.settings.userAgentString

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (overlay.visibility != View.VISIBLE && web.canGoBack()) {
                    web.goBack()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPress < 2000) {
                    finish()
                } else {
                    lastBackPress = now
                    Toast.makeText(this@MainActivity, R.string.press_back_again, Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        syncSelection()
    }

    /** 根据当前选中的服务器/账户决定是否需要（重新）登录。 */
    private fun syncSelection() {
        val cur = repo.current()
        if (cur == null) {
            // 尚未配置服务器：进入服务器设置；若用户未添加就返回，则退出
            if (setupLaunched) {
                finish()
            } else {
                setupLaunched = true
                startActivity(Intent(this, ServerListActivity::class.java).putExtra(ServerListActivity.EXTRA_FIRST_RUN, true))
            }
            return
        }
        setupLaunched = false
        val (s, a) = cur
        val key = listOf(s.id, s.type.name, s.url, s.trustSelfSigned, a.id, a.username, a.encPassword).joinToString("|")
        if (key != loadedKey) {
            loadedKey = key
            server = s
            account = a
            userLoggedOut = false
            lastValidFragment = null
            reloginTimes.clear()
            login()
        } else {
            // 名称等显示信息可能已修改
            server = s
            account = a
        }
    }

    override fun onPause() {
        web.onPause()
        // CookieManager.flush() 涉及磁盘 I/O，放到后台线程避免阻塞切后台动画
        io.execute { CookieManager.getInstance().flush() }
        super.onPause()
    }

    override fun onDestroy() {
        cancelPendingWake()
        cancelPendingOpenWrtRetry()
        swipeRefresh.removeCallbacks(stopRefreshFallback)
        io.shutdownNow()
        dlExecutor.shutdownNow()
        web.stopLoading()
        (web.parent as? ViewGroup)?.removeView(web)
        web.clearHistory()
        web.destroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        web.overScrollMode = View.OVER_SCROLL_NEVER

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                val path = url.path ?: return null
                // 快速过滤：99% 的静态/接口请求不是 .js，直接放行避免任何对象分配与正则匹配
                if (!path.endsWith(".js")) return null
                val s = server ?: return null
                if (s.type != ServerType.OMV) return null
                if ((url.scheme == "http" || url.scheme == "https") && originOf(url) == s.origin) {
                    if (MAIN_JS_REGEX.matches(path)) {
                        return loadPatchedMainJs(url.toString(), s)
                    }
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                val s = server ?: return false
                if (url.scheme == "http" || url.scheme == "https") {
                    if (originOf(url) == s.origin) {
                        if (s.type == ServerType.OPENWRT && url.path.orEmpty().trimEnd('/').endsWith("/logout")) {
                            performOpenWrtLogout(url.toString(), s)
                            return true
                        }
                        return false
                    }
                }
                // M10: 仅放行安全外部 scheme，防止 intent:/file:/content: 触发任意组件
                if (url.scheme?.lowercase() in ALLOWED_EXTERNAL_SCHEMES) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (_: Exception) {
                    }
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val s = server ?: return
                if (s.type != ServerType.OMV) return
                // 不支持 document-start 脚本的旧 WebView 的退路
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    val script = currentScript
                    if (script != null && url != null && originOf(Uri.parse(url)) == s.origin) {
                        view.evaluateJavascript(script, null)
                    }
                }
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                if (waitingFirstPage) {
                    waitingFirstPage = false
                    hideOverlay()
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (waitingFirstPage) {
                    waitingFirstPage = false
                    hideOverlay()
                }
                if (swipeRefresh.isRefreshing) {
                    swipeRefresh.removeCallbacks(stopRefreshFallback)
                    swipeRefresh.isRefreshing = false
                }
                val s = server
                if (s?.type == ServerType.OPENWRT) {
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
                        url != null && originOf(Uri.parse(url)) == s.origin
                    ) {
                        view.evaluateJavascript(cachedOpenWrtScript ?: buildOpenWrtScript(), null)
                    }
                } else {
                    checkRoute(url)
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                // H2: 仅在 OpenWrt 自动登录过程中收到主框架 403 时重试，避免误判已登录后的无权限页面
                if (server?.type == ServerType.OPENWRT &&
                    awaitingOpenWrtLogin &&
                    request.isForMainFrame &&
                    errorResponse.statusCode == 403
                ) {
                    performOpenWrtAutoLogin()
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                // M4: 仅对 OMV 调用 checkRoute，避免 OpenWrt 误入 OMV 重登录路径
                if (server?.type == ServerType.OMV) {
                    checkRoute(url)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    waitingFirstPage = false
                    if (swipeRefresh.isRefreshing) {
                        swipeRefresh.removeCallbacks(stopRefreshFallback)
                        swipeRefresh.isRefreshing = false
                    }
                    showError(
                        getString(R.string.page_load_error, server?.displayName ?: ""),
                        error.description?.toString()
                    )
                }
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                val s = server
                val host = Uri.parse(error.url).host?.lowercase()
                if (s != null && s.trustSelfSigned && host != null && host == s.host) {
                    handler.proceed()
                } else {
                    handler.cancel()
                    showError(getString(R.string.page_load_error, s?.displayName ?: ""), "SSL error (${error.primaryError})")
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (newProgress in 1..99) {
                    progress.visibility = View.VISIBLE
                    progress.progress = newProgress
                } else {
                    progress.visibility = View.GONE
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    fileChooser.launch(fileChooserParams.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        // 普通 http(s) 下载
        web.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.startsWith("http")) return@setDownloadListener
            try {
                val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val req = DownloadManager.Request(Uri.parse(url))
                    .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                    .addRequestHeader("User-Agent", userAgent)
                    .setMimeType(mimeType)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, e.localizedMessage, Toast.LENGTH_LONG).show()
            }
        }
    }

    // H5: 复用统一的 origin 规范化实现（scheme/host 小写，剔除默认端口 80/443）
    private fun originOf(u: Uri): String = ServerRepository.originOf(u)

    /** M9: JSONObject.toString() 不会转义 U+2028/U+2029，注入 JS 前统一转义防止语法错误。 */
    private fun escapeJsonForJs(json: String): String =
        json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

    private fun flushCookiesAsync(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastCookieFlushMs < 10_000L) return
        lastCookieFlushMs = now
        io.execute { CookieManager.getInstance().flush() }
    }

    // ------------------------------------------------------------------ 登录

    private fun login(target: String = "/#/dashboard") {
        cancelPendingWake()
        val s = server ?: return
        val a = account ?: return
        if (s.type == ServerType.OPENWRT) {
            loginOpenWrt(s, a)
            return
        }
        val ua = web.settings.userAgentString
        loggingIn = true
        val gen = ++loginGen
        showLoading(getString(R.string.logging_in, s.displayName))
        io.execute {
            val result = try {
                val pw = CryptoManager.decrypt(a.encPassword, a.id)
                OmvAuth.login(s, a.username, pw, ua)
            } catch (e: Exception) {
                OmvAuth.Result.Failure(getString(R.string.decrypt_failed))
            }
            runOnUiThread {
                if (gen != loginGen || isDestroyed) return@runOnUiThread
                onLoginResult(s, a, result, target)
            }
        }
    }

    private fun onLoginResult(s: Server, a: Account, result: OmvAuth.Result, target: String) {
        when (result) {
            is OmvAuth.Result.Failure -> {
                loggingIn = false
                showError(getString(R.string.login_failed, s.displayName), result.message)
            }
            is OmvAuth.Result.Success -> {
                applyCookies(s, result.cookies) {
                    installSession(s, a, result)
                    loggingIn = false
                    waitingFirstPage = true
                    // 加一个查询参数，确保即使是同一 origin 也会完整重新加载页面
                    web.loadUrl(s.url.trimEnd('/') + "/?_=" + System.currentTimeMillis() + target)
                }
            }
        }
    }

    private fun applyCookies(s: Server, cookies: List<String>, done: () -> Unit) {
        val cm = CookieManager.getInstance()
        val url = s.url.trimEnd('/') + "/"
        if (cookies.isEmpty()) {
            done(); return
        }
        var remaining = cookies.size
        cookies.forEach { c ->
            cm.setCookie(url, c) {
                if (isDestroyed) return@setCookie
                remaining--
                if (remaining == 0) {
                    flushCookiesAsync(force = true)
                    done()
                }
            }
        }
    }

    /** 生成本次会话的注入脚本，并注册为 document-start 脚本（仅限当前服务器 origin）。 */
    private fun installSession(s: Server, a: Account, r: OmvAuth.Result.Success) {
        val useLegacy = !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        val tok = if (useLegacy) UUID.randomUUID().toString() else ""
        bridgeToken = tok
        val cfg = JSONObject().apply {
            put("username", r.username)
            put("permissions", r.permissionsJson)
            put("token", UUID.randomUUID().toString())
            put("menuTitle", getString(R.string.switch_account))
            put("menuSubtitle", "${a.username} @ ${s.displayName}")
            if (useLegacy) put("bridgeToken", tok)
        }
        val script = injectTemplate.replace("__OMVAPP_CONFIG__", escapeJsonForJs(cfg.toString()))
        currentScript = script
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler?.remove()
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(web, script, setOf(s.origin))
        }
        setupMessageChannel(s.origin)
    }

    @SuppressLint("JavascriptInterface", "AddJavascriptInterface")
    private fun setupMessageChannel(origin: String) {
        if (messageOrigin == origin) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            if (messageOrigin != null) WebViewCompat.removeWebMessageListener(web, "OmvApp")
            WebViewCompat.addWebMessageListener(web, "OmvApp", setOf(origin)) { _, message, _, isMainFrame, _ ->
                if (isMainFrame) onBridgeMessage(message.data ?: "")
            }
        } else if (!legacyBridgeAdded) {
            legacyBridgeAdded = true
            web.addJavascriptInterface(LegacyBridge(), "OmvApp")
        }
        messageOrigin = origin
    }

    /** 旧版 WebView 的退路：校验主框架 origin 与每次会话随机 token，防止跨源 iframe 调用。 */
    private inner class LegacyBridge {
        @JavascriptInterface
        fun postMessage(msg: String) {
            runOnUiThread {
                val u = web.url ?: return@runOnUiThread
                if (originOf(Uri.parse(u)) != server?.origin) return@runOnUiThread
                val tok = bridgeToken
                if (tok.isEmpty()) return@runOnUiThread
                val prefix = "tok:$tok:"
                if (!msg.startsWith(prefix)) return@runOnUiThread
                onBridgeMessage(msg.removePrefix(prefix))
            }
        }
    }

    private fun buildOpenWrtScript(): String {
        val useLegacy = !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        val tok = if (useLegacy) bridgeToken else ""
        val cfg = JSONObject().apply {
            put("menuTitle", getString(R.string.switch_account))
            if (useLegacy) put("bridgeToken", tok)
        }
        return openWrtInjectTemplate.replace("__OMVAPP_CONFIG__", escapeJsonForJs(cfg.toString()))
    }

    private fun cancelPendingOpenWrtRetry() {
        pendingOpenWrtRetry?.let { root.removeCallbacks(it) }
        pendingOpenWrtRetry = null
    }

    private fun loginOpenWrt(s: Server, a: Account) {
        cancelPendingOpenWrtRetry()
        // 移除可能残留的 OMV document-start 脚本，并注册 OpenWrt 的 document-start 脚本（M11）
        scriptHandler?.remove()
        scriptHandler = null
        currentScript = null
        val useLegacy = !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        bridgeToken = if (useLegacy) UUID.randomUUID().toString() else ""
        val script = buildOpenWrtScript()
        cachedOpenWrtScript = script
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(web, script, setOf(s.origin))
        }
        setupMessageChannel(s.origin)

        openWrtLoginAttempts = 0
        lastOpenWrtLoginMs = 0L
        awaitingOpenWrtLogin = true
        loggingIn = true
        val gen = ++loginGen
        showLoading(getString(R.string.logging_in, s.displayName))
        CookieManager.getInstance().removeAllCookies {
            flushCookiesAsync(force = true)
            runOnUiThread {
                if (gen != loginGen || isDestroyed) return@runOnUiThread
                loggingIn = false
                performOpenWrtAutoLogin()
            }
        }
    }

    private fun performOpenWrtAutoLogin() {
        val s = server ?: return
        if (s.type != ServerType.OPENWRT) return
        val a = account ?: return

        // H1: 先检查最大重试次数，确保密码错误等场景一定会进入错误提示态
        if (openWrtLoginAttempts >= 2) {
            awaitingOpenWrtLogin = false
            cancelPendingOpenWrtRetry()
            showError(getString(R.string.login_failed, s.displayName), "用户名或密码错误")
            return
        }

        // H1: 节流改为延迟重试，避免 1.5s 内重复触发被静默丢弃导致卡死
        val now = System.currentTimeMillis()
        val waitMs = 1500L - (now - lastOpenWrtLoginMs)
        if (waitMs > 0) {
            if (pendingOpenWrtRetry == null) {
                val gen = loginGen
                val r = Runnable {
                    pendingOpenWrtRetry = null
                    if (gen == loginGen && !isDestroyed && awaitingOpenWrtLogin) {
                        performOpenWrtAutoLogin()
                    }
                }
                pendingOpenWrtRetry = r
                root.postDelayed(r, waitMs)
            }
            return
        }

        cancelPendingOpenWrtRetry()
        awaitingOpenWrtLogin = true
        lastOpenWrtLoginMs = now
        openWrtLoginAttempts++
        val gen = loginGen
        io.execute {
            val pw = try {
                CryptoManager.decrypt(a.encPassword, a.id)
            } catch (_: Exception) {
                runOnUiThread {
                    if (gen == loginGen && !isDestroyed) {
                        awaitingOpenWrtLogin = false
                        showError(getString(R.string.login_failed, s.displayName), getString(R.string.decrypt_failed))
                    }
                }
                return@execute
            }
            val body = ("luci_username=" + URLEncoder.encode(a.username, "UTF-8") +
                "&luci_password=" + URLEncoder.encode(pw, "UTF-8")).toByteArray(Charsets.UTF_8)
            val loginUrl = s.url.trimEnd('/') + "/cgi-bin/luci"
            runOnUiThread {
                if (gen != loginGen || isDestroyed) return@runOnUiThread
                waitingFirstPage = true
                web.postUrl(loginUrl, body)
            }
        }
    }

    private fun performOpenWrtLogout(logoutUrl: String, s: Server) {
        cancelPendingOpenWrtRetry()
        awaitingOpenWrtLogin = false
        val cookie = CookieManager.getInstance().getCookie(logoutUrl)
        OpenWrtAuth.logoutAsync(logoutUrl, s.trustSelfSigned, cookie, webUserAgent)
        userLoggedOut = true
        web.stopLoading()
        web.loadUrl("about:blank")
        CookieManager.getInstance().removeAllCookies {
            flushCookiesAsync(force = true)
        }
        showLoggedOut()
    }

    private fun onBridgeMessage(msg: String) {
        when {
            msg == "openSwitcher" -> showSwitcher()
            msg == "logout:user" -> userLoggedOut = true
            msg == "logout:auto" -> userLoggedOut = false
            msg == "openwrt:login" -> if (!userLoggedOut) {
                awaitingOpenWrtLogin = true
                performOpenWrtAutoLogin()
            }
            msg == "openwrt:loggedIn" -> {
                awaitingOpenWrtLogin = false
                cancelPendingOpenWrtRetry()
                openWrtLoginAttempts = 0
                flushCookiesAsync(force = false)
            }
            msg == "ptr:1" -> canPullToRefresh = true
            msg == "ptr:0" -> canPullToRefresh = false
            msg.startsWith("theme:") -> applyTheme(msg.removePrefix("theme:"))
            msg.startsWith("download:") -> saveDownload(msg.removePrefix("download:"))
            msg.startsWith("downloadError:") ->
                Toast.makeText(this, msg.removePrefix("downloadError:"), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 对 OMV 前端的 main.*.js 做最小补丁，仅分离侧边栏父级菜单的点击行为：
     *  - 点右侧 > 箭头：仅展开/收起子菜单，不导航、不收起侧边栏；
     *  - 点左侧文字：仅导航至对应主页面并收起侧边栏，不自动展开子菜单。
     * 带原子内存 + 磁盘二级缓存、HTTP/Content-Type 校验与 gzip 传输。
     */
    private fun loadPatchedMainJs(urlStr: String, s: Server): WebResourceResponse? {
        mainJsCache?.let { if (it.url == urlStr) return WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(it.bytes)) }
        synchronized(mainJsLock) {
            mainJsCache?.let { if (it.url == urlStr) return WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(it.bytes)) }
            var conn: HttpURLConnection? = null
            return try {
                val diskFile = mainJsCacheFile(urlStr)
                val loaded = if (isValidCachedJs(diskFile)) {
                    diskFile.readBytes()
                } else {
                    if (diskFile.exists()) diskFile.delete()
                    conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        if (this is HttpsURLConnection && s.trustSelfSigned) {
                            sslSocketFactory = OmvAuth.trustAllFactory
                            hostnameVerifier = OmvAuth.trustAllHostnameVerifier
                        }
                        connectTimeout = 10_000
                        readTimeout = 20_000
                        instanceFollowRedirects = false
                        setRequestProperty("Accept-Encoding", "gzip")
                        if (webUserAgent.isNotBlank()) setRequestProperty("User-Agent", webUserAgent)
                        CookieManager.getInstance().getCookie(urlStr)?.let { setRequestProperty("Cookie", it) }
                    }
                    // H3: 校验响应码、Content-Type 与内容起始字符，防止 HTML/错误页投毒永久缓存
                    val code = conn.responseCode
                    val contentType = conn.contentType.orEmpty().lowercase()
                    if (code != 200 || !contentType.contains("javascript")) {
                        return null
                    }
                    val rawStream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                        GZIPInputStream(conn.inputStream)
                    } else {
                        conn.inputStream
                    }
                    val raw = rawStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                    val trimmed = raw.trimStart()
                    if (trimmed.isEmpty() || trimmed.startsWith("<")) {
                        return null
                    }

                    var patched = raw.replace(
                        ON_CLICK_PATCH_REGEX,
                        """onClick($1){window.__omvClickArrow?$1.children&&$1.children.length>0&&($1.expanded=!$1.expanded):$1.url&&this.router.navigate([$1.url])}"""
                    )
                    patched = patched.replace(
                        "this.item.active=!1,this.item.expanded=this.matchesUrl(",
                        "this.item.active=!1,this.item.expanded=window.__omvClickText?!1:this.matchesUrl("
                    )
                    patched.toByteArray(Charsets.UTF_8).also { out ->
                        writeMainJsDiskCache(diskFile, out)
                    }
                }
                mainJsCache = MainJsCache(urlStr, loaded)
                WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(loaded))
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun isValidCachedJs(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return try {
            val head = ByteArray(16)
            val n = file.inputStream().use { it.read(head) }
            if (n <= 0) return false
            val s = String(head, 0, n, Charsets.UTF_8).trimStart()
            s.isNotEmpty() && !s.startsWith("<")
        } catch (_: Exception) {
            false
        }
    }

    private fun mainJsCacheFile(urlStr: String): File {
        val dir = File(cacheDir, "mainjs")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$MAIN_JS_PATCH_VERSION|$urlStr".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$digest.js")
    }

    private fun writeMainJsDiskCache(target: File, data: ByteArray) {
        try {
            val dir = target.parentFile ?: return
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "${target.name}.${UUID.randomUUID()}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return
            }
            // 仅保留最近 3 份缓存，防止长期积累占用空间
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".js") } ?: return
            if (files.size > MAX_DISK_CACHE_FILES) {
                files.sortedByDescending { it.lastModified() }
                    .drop(MAX_DISK_CACHE_FILES)
                    .forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }

    /** 记录最近一次正常页面路由；OMV 跳到登录页时：会话过期则自动重新登录，用户主动退出则显示提示。 */
    private fun checkRoute(url: String?) {
        if (url == null || loggingIn) return
        val s = server ?: return
        val u = Uri.parse(url)
        if (originOf(u) != s.origin) return
        val frag = u.fragment ?: return

        val isSpecialRoute = frag.startsWith("/login") ||
            frag.startsWith("/503") ||
            frag.startsWith("/404") ||
            frag.startsWith("/guruMeditation") ||
            frag.startsWith("/reload") ||
            frag.startsWith("/standby") ||
            frag.startsWith("/shutdown")
        if (frag.isNotBlank() && !isSpecialRoute) {
            lastValidFragment = frag
        }

        if (!frag.startsWith("/login")) return

        if (userLoggedOut) {
            showLoggedOut()
            return
        }
        val now = SystemClock.elapsedRealtime()
        while (reloginTimes.isNotEmpty() && now - reloginTimes.first() > 60_000) reloginTimes.removeFirst()
        if (reloginTimes.size >= 3) {
            showError(getString(R.string.login_failed, s.displayName), null)
            return
        }
        reloginTimes.addLast(now)
        login(target = "/#" + (lastValidFragment ?: "/dashboard"))
    }

    // ------------------------------------------------------------------ 界面状态

    private fun showLoading(text: String) {
        swipeRefresh.isEnabled = false
        swipeRefresh.isRefreshing = false
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        overlayText.text = text
        overlayDetail.visibility = View.GONE
        btnRetry.visibility = View.GONE
        btnSwitch.visibility = View.GONE
        btnWake.visibility = View.GONE
    }

    private fun showError(text: String, detail: String?) {
        swipeRefresh.isEnabled = false
        swipeRefresh.isRefreshing = false
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.GONE
        overlayText.text = text
        overlayDetail.text = detail ?: ""
        overlayDetail.visibility = if (detail.isNullOrBlank()) View.GONE else View.VISIBLE
        btnRetry.text = getString(R.string.retry)
        btnRetry.setOnClickListener {
            reloginTimes.clear()
            login(target = "/#" + (lastValidFragment ?: "/dashboard"))
        }
        btnRetry.visibility = View.VISIBLE
        btnSwitch.visibility = View.VISIBLE
        btnWake.visibility = if (server?.isWolEnabled == true) View.VISIBLE else View.GONE
    }

    private fun showLoggedOut() {
        swipeRefresh.isEnabled = false
        swipeRefresh.isRefreshing = false
        overlay.visibility = View.VISIBLE
        spinner.visibility = View.GONE
        overlayText.text = getString(R.string.logged_out)
        overlayDetail.text = account?.let { a -> "${a.username} @ ${server?.displayName}" } ?: ""
        overlayDetail.visibility = View.VISIBLE
        btnRetry.text = getString(R.string.login_again)
        btnRetry.setOnClickListener {
            userLoggedOut = false
            reloginTimes.clear()
            login()
        }
        btnRetry.visibility = View.VISIBLE
        btnSwitch.visibility = View.VISIBLE
        btnWake.visibility = View.GONE
    }

    private fun cancelPendingWake() {
        pendingWakeRunnable?.let { root.removeCallbacks(it) }
        pendingWakeRunnable = null
    }

    /** 发送 5 个 WoL 魔术唤醒包（端口 9、TTL 64、间隔 1ms），等待 20 秒后自动重试登录。 */
    private fun wakeAndLogin() {
        val s = server ?: return
        val host = s.host ?: return
        if (!s.isWolEnabled) return

        cancelPendingWake()
        val gen = ++loginGen
        showLoading(getString(R.string.wol_sending, s.displayName))

        io.execute {
            val broadcastResult = try {
                Result.success(
                    WolSender.sendMagicPackets(
                        host = host,
                        mac = s.wolMac,
                        subnetMask = s.wolSubnetMask,
                        count = 5,
                        port = 9,
                        ttl = 64,
                        intervalMs = 1L,
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }

            runOnUiThread {
                if (gen != loginGen || isDestroyed) return@runOnUiThread
                broadcastResult.fold(
                    onSuccess = { broadcastIp ->
                        var remainingSec = 20
                        showLoading(getString(R.string.wol_waiting, broadcastIp, remainingSec))
                        val tick = object : Runnable {
                            override fun run() {
                                if (gen != loginGen || isDestroyed) {
                                    pendingWakeRunnable = null
                                    return
                                }
                                remainingSec--
                                if (remainingSec > 0) {
                                    overlayText.text = getString(R.string.wol_waiting, broadcastIp, remainingSec)
                                    root.postDelayed(this, 1_000L)
                                } else {
                                    pendingWakeRunnable = null
                                    userLoggedOut = false
                                    reloginTimes.clear()
                                    login(target = "/#" + (lastValidFragment ?: "/dashboard"))
                                }
                            }
                        }
                        pendingWakeRunnable = tick
                        root.postDelayed(tick, 1_000L)
                    },
                    onFailure = { err ->
                        showError(
                            getString(R.string.login_failed, s.displayName),
                            getString(R.string.wol_failed, err.localizedMessage ?: err.javaClass.simpleName)
                        )
                    }
                )
            }
        }
    }

    private fun hideOverlay() {
        overlay.visibility = View.GONE
        swipeRefresh.isEnabled = true
    }

    private fun showSwitcher() {
        AccountSwitcher.show(this, repo) { s, a ->
            repo.setCurrent(s.id, a.id)
            loadedKey = null
            syncSelection()
        }
    }

    /** 根据 OMV 页面的配色同步状态栏/导航栏区域颜色。格式："rgb(..)|rgb(..)" */
    private fun applyTheme(spec: String) {
        val parts = spec.split("|")
        val top = parseCssColor(parts.getOrNull(0)) ?: return
        val body = parseCssColor(parts.getOrNull(1)) ?: top
        statusScrim.setBackgroundColor(top)
        root.setBackgroundColor(body)
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        ctl.isAppearanceLightStatusBars = ColorUtils.calculateLuminance(top) > 0.5
        ctl.isAppearanceLightNavigationBars = ColorUtils.calculateLuminance(body) > 0.5
    }

    private fun parseCssColor(s: String?): Int? {
        if (s == null) return null
        val m = CSS_RGB_REGEX.find(s) ?: return null
        val (r, g, b) = m.destructured
        return Color.rgb(r.toFloat().toInt(), g.toFloat().toInt(), b.toFloat().toInt())
    }

    // ------------------------------------------------------------------ blob 下载

    private fun saveDownload(json: String) {
        dlExecutor.execute {
            val msg = try {
                val o = JSONObject(json)
                val name = o.optString("name", "download").replace(BAD_FILENAME_REGEX, "_").ifBlank { "download" }
                val mime = o.optString("mime", "application/octet-stream")
                val dataUrl = o.getString("data")
                val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OMV")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore insert failed")
                    val out = contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Failed to open output stream")
                    out.use { it.write(bytes) }
                    "${Environment.DIRECTORY_DOWNLOADS}/OMV/$name"
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    val f = File(dir, name)
                    f.writeBytes(bytes)
                    f.absolutePath
                }
            } catch (e: Exception) {
                e.localizedMessage ?: e.javaClass.simpleName
            }
            runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }
    }
}
