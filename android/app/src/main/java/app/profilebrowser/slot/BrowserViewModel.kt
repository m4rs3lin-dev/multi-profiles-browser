package app.profilebrowser.slot

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.profilebrowser.data.LaunchConfig
import app.profilebrowser.data.ProxyType
import app.profilebrowser.R
import app.profilebrowser.fp.EngineInfo
import app.profilebrowser.fp.FingerprintScript
import app.profilebrowser.net.LocalProxy
import app.profilebrowser.net.TunnelState
import app.profilebrowser.net.UpstreamConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File

enum class Screen { BROWSER, TABS, BOOKMARKS, HISTORY, DOWNLOADS, LEAK, INFO }

class Tab(val id: Int, val incognito: Boolean, val webView: WebView) {
    var title by mutableStateOf("")
    var url by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
}

class BrowserViewModel(val app: Application, val cfg: LaunchConfig) : AndroidViewModel(app) {
    private val main = Handler(Looper.getMainLooper())
    val profile = cfg.profile
    val engineVersion = EngineInfo.version(app)
    val spec = FingerprintScript.spec(cfg, engineVersion)
    private val script = FingerprintScript.build(spec)
    val docStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    val multiProfile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    val proxyOverrideSupported = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    val data = ProfileData(File(app.filesDir, "pdata/${profile.id}").apply { mkdirs() })
    val downloads = mutableStateListOf<DownloadItem>()
    val tabs = mutableStateListOf<Tab>()
    var current by mutableIntStateOf(-1)
    var screen by mutableStateOf(Screen.BROWSER)
    var textZoom by mutableIntStateOf(100)
    var snack by mutableStateOf<Int?>(null)
    /** Фатальная блокировка запуска (например, WebView не умеет PROXY_OVERRIDE → без kill switch работать нельзя). */
    var blockedReason by mutableStateOf<Int?>(null)
    var overrideApplied by mutableStateOf(false)

    private val _tunnel = MutableStateFlow(TunnelState.CONNECTING)
    val tunnel: StateFlow<TunnelState> = _tunnel.asStateFlow()
    var tunnelError by mutableStateOf("")
    var tunnelStateCompose by mutableStateOf(TunnelState.CONNECTING)

    var proxy: LocalProxy? = null
    private var nextId = 1
    private var hostContext: Context = app
    var fileChooser: ((ValueCallback<Array<Uri>>, android.webkit.WebChromeClient.FileChooserParams) -> Boolean)? = null
    var findVisible by mutableStateOf(false)
    var findQuery by mutableStateOf("")
    var findCount by mutableStateOf("")
    val leak = LeakCheck(this)

    val isDirect get() = cfg.proxy == null || cfg.proxy.type == ProxyType.DIRECT

    private fun upstream(): UpstreamConfig {
        val p = cfg.proxy
        return if (p == null || p.type == ProxyType.DIRECT) UpstreamConfig(ProxyType.DIRECT, "", 0)
        else UpstreamConfig(p.type, p.host, p.port, cfg.login, cfg.password)
    }

    init {
        if (SlotStartup.task != SlotControl.TASK_EXPORT_COOKIES) startNetwork()
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                report(); delay(10_000)
            }
        }
    }

    private fun contentCall(method: String, arg: String?, extras: android.os.Bundle? = null) = runCatching {
        app.contentResolver.call(Uri.parse("content://${app.packageName}.config"), method, arg, extras)
    }

    private fun report() {
        val st = when {
            blockedReason != null -> "blocked"
            _tunnel.value == TunnelState.UP -> "up"
            _tunnel.value == TunnelState.DOWN -> "down"
            else -> "connecting"
        }
        contentCall("status", profile.id, android.os.Bundle().apply { putString("state", st) })
        contentCall("touch", profile.id)
    }

    // ------------------------------------------------------------------ сеть / kill switch
    private fun startNetwork() {
        if (!proxyOverrideSupported) {
            if (isDirect) { overrideApplied = true; setTunnel(TunnelState.UP, ""); return }
            // Без PROXY_OVERRIDE нельзя гарантировать, что трафик идёт через прокси → не запускаем вообще.
            blockedReason = R.string.blocked_no_override
            setTunnel(TunnelState.DOWN, "PROXY_OVERRIDE not supported"); return
        }
        val lp = LocalProxy(upstream()) { s, err -> main.post { setTunnel(s, err) } }
        proxy = lp
        lp.start()
        // Только одно правило: 127.0.0.1:port. НИКАКОГО addDirect() — при падении туннеля запросы не идут напрямую.
        val conf = ProxyConfig.Builder().addProxyRule("127.0.0.1:${lp.port}").build()
        ProxyController.getInstance().setProxyOverride(conf, ContextCompat.getMainExecutor(app)) {
            overrideApplied = true
            if (tabs.isEmpty() && blockedReason == null) openStartTab()
        }
        main.postDelayed({
            if (!overrideApplied) blockedReason = R.string.blocked_override_timeout
        }, 8000)
    }

    private fun setTunnel(s: TunnelState, err: String) {
        _tunnel.value = s; tunnelStateCompose = s; tunnelError = err
        if (s != TunnelState.UP) tabs.forEach { it.webView.stopLoading() }
        Thread { report() }.start()
    }

    fun retryTunnel() { proxy?.recheck() }

    // ------------------------------------------------------------------ вкладки
    fun attach(a: Activity) { hostContext = a; tabs.forEach { (it.webView.context as? MutableContextWrapper)?.baseContext = a } }
    fun detach() { tabs.forEach { (it.webView.context as? MutableContextWrapper)?.baseContext = app } ; hostContext = app }

    private fun openStartTab() {
        if (SlotStartup.task == SlotControl.TASK_LEAK) { SlotStartup.task = null; screen = Screen.LEAK; leak.run() }
        newTab(profile.homepage, false)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun newTab(url: String?, incognito: Boolean, transport: Message? = null): Tab? {
        if (blockedReason != null) return null
        val wv = WebView(MutableContextWrapper(hostContext))
        var cm: CookieManager = CookieManager.getInstance()
        if (incognito) {
            if (!multiProfile) { snack = R.string.incognito_unsupported; wv.destroy(); return null }
            WebViewCompat.setProfile(wv, INCOGNITO)
            cm = ProfileStore.getInstance().getOrCreateProfile(INCOGNITO).cookieManager
        }
        configure(wv, cm)
        val tab = Tab(nextId++, incognito, wv)
        wv.webViewClient = client(tab)
        wv.webChromeClient = chrome(tab)
        wv.setDownloadListener { u, ua, cd, mime, _ -> startDownload(u, ua, cd, mime) }
        wv.setFindListener { active, count, _ ->
            findCount = if (count == 0) "0" else "${active + 1}/$count"
        }
        tabs.add(tab); current = tabs.lastIndex
        if (transport != null) {
            (transport.obj as WebView.WebViewTransport).webView = wv; transport.sendToTarget()
        } else if (!url.isNullOrBlank()) load(tab, url)
        return tab
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(wv: WebView, cm: CookieManager) {
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        @Suppress("DEPRECATION") run { s.databaseEnabled = true; s.saveFormData = false; s.setGeolocationEnabled(false) }
        s.userAgentString = spec.ua           // без маркера "; wv)"
        s.setSupportZoom(true); s.builtInZoomControls = true; s.displayZoomControls = false
        s.setSupportMultipleWindows(true); s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false; s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.useWideViewPort = true; s.loadWithOverviewMode = true
        s.textZoom = textZoom
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (cfg.profile.net.disableAutofill) wv.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, !cfg.profile.net.blockThirdPartyCookies)
        // Не светим имя пакета заголовком X-Requested-With.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        if (docStartSupported) WebViewCompat.addDocumentStartJavaScript(wv, script, setOf("*"))
    }

    fun configureForLeak(wv: WebView) = configure(wv, CookieManager.getInstance())

    private fun blockedResponse(): WebResourceResponse {
        val html = "<html><meta charset=utf-8><body style='font-family:sans-serif;padding:24px'><h3>Прокси недоступен</h3><p>Kill switch: прямое соединение запрещено.</p></body></html>"
        return WebResourceResponse("text/html", "utf-8", 503, "Proxy unavailable", mapOf("X-PB-Kill-Switch" to "1"), ByteArrayInputStream(html.toByteArray()))
    }

    private fun client(tab: Tab) = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (_tunnel.value != TunnelState.UP) return blockedResponse()
            if (cfg.profile.net.blockTrackers && Trackers.isTracker(request.url.host))
                return WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            return null
        }
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val sch = request.url.scheme?.lowercase()
            if (sch in setOf("http", "https", "about", "data", "blob", "javascript")) return false
            snack = R.string.external_scheme_blocked
            return true
        }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.url = url
            if (!docStartSupported) view.evaluateJavascript(script, null)   // запоздалая инъекция (в отчёте помечено)
        }
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            tab.url = url; tab.canBack = view.canGoBack(); tab.canForward = view.canGoForward()
        }
        override fun onPageFinished(view: WebView, url: String) {
            tab.canBack = view.canGoBack(); tab.canForward = view.canGoForward()
            if (!tab.incognito && url.startsWith("http")) data.addHistory(url, view.title ?: "")
        }
    }

    private fun chrome(tab: Tab) = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) { tab.progress = p }
        override fun onReceivedTitle(view: WebView, t: String?) { tab.title = t ?: "" }
        override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) { callback.invoke(origin, false, false) }
        override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean =
            fileChooser?.invoke(cb, p) ?: false
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            return newTab(null, tab.incognito, resultMsg) != null
        }
        override fun onCloseWindow(window: WebView) { tabs.firstOrNull { it.webView === window }?.let { closeTab(it) } }
    }

    // ------------------------------------------------------------------ действия
    fun currentTab(): Tab? = tabs.getOrNull(current)

    fun resolveInput(raw: String): String {
        val t = raw.trim()
        if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("about:")) return t
        val looksLikeHost = !t.contains(' ') && (t.contains('.') || t.startsWith("localhost")) && !t.endsWith(".")
        if (looksLikeHost) return "https://$t"
        val tpl = when (cfg.settings.searchEngine) {
            "startpage" -> "https://www.startpage.com/do/search?q=%s"
            "bing" -> "https://www.bing.com/search?q=%s"
            "google" -> "https://www.google.com/search?q=%s"
            else -> "https://duckduckgo.com/?q=%s"
        }
        return tpl.replace("%s", Uri.encode(t))
    }

    fun load(tab: Tab, raw: String) {
        if (_tunnel.value != TunnelState.UP) { snack = R.string.proxy_down_banner_short; return }
        tab.webView.loadUrl(resolveInput(raw))
    }

    fun closeTab(tab: Tab) {
        val idx = tabs.indexOf(tab); if (idx < 0) return
        tabs.removeAt(idx)
        (tab.webView.parent as? android.view.ViewGroup)?.removeView(tab.webView)
        tab.webView.destroy()
        if (tabs.isEmpty()) { current = -1; newTab(profile.homepage, false) }
        else current = current.coerceAtMost(tabs.lastIndex).let { if (idx < it) it - 1 else it }.coerceIn(0, tabs.lastIndex)
        if (tab.incognito && tabs.none { it.incognito }) dropIncognitoProfile()
    }

    private fun dropIncognitoProfile() {
        if (!multiProfile) return
        main.postDelayed({
            runCatching { ProfileStore.getInstance().deleteProfile(INCOGNITO) }
        }, 600)
    }

    fun setZoom(z: Int) { textZoom = z; tabs.forEach { it.webView.settings.textZoom = z } }

    fun find(q: String) { findQuery = q; currentTab()?.webView?.let { if (q.isEmpty()) { it.clearMatches(); findCount = "" } else it.findAllAsync(q) } }
    fun findNext(fwd: Boolean) { currentTab()?.webView?.findNext(fwd) }
    fun closeFind() { findVisible = false; findQuery = ""; findCount = ""; currentTab()?.webView?.clearMatches() }

    // ------------------------------------------------------------------ загрузки
    private fun startDownload(url: String, ua: String?, cd: String?, mime: String?) {
        val port = proxy?.port
        if (port == null && !isDirect) { snack = R.string.proxy_down_banner_short; return }
        val dir = File(app.getExternalFilesDir(null), "dl_${profile.id.take(8)}").apply { mkdirs() }
        val cookie = CookieManager.getInstance().getCookie(url)
        val item = DownloadItem(url, android.webkit.URLUtil.guessFileName(url, cd, mime))
        downloads.add(0, item)
        Thread { Downloader.run(item, dir, port, ua ?: spec.ua, cookie) }.start()
        snack = R.string.download_started
    }

    // ------------------------------------------------------------------ куки: экспорт/импорт для бэкапа
    fun exportCookiesToMain(): Boolean {
        val origins = linkedSetOf<String>()
        fun add(u: String) = runCatching { Uri.parse(u).let { if (it.host != null) origins.add("${it.scheme}://${it.host}") } }
        add(profile.homepage); data.history.forEach { add(it.url) }; data.bookmarks.forEach { add(it.url) }
        val cm = CookieManager.getInstance(); cm.flush()
        val obj = org.json.JSONObject()
        origins.forEach { o -> cm.getCookie(o)?.takeIf { it.isNotEmpty() }?.let { obj.put(o, it) } }
        contentCall("cookies_export", profile.id, android.os.Bundle().apply { putString("json", obj.toString()) })
        return true
    }

    fun importPendingCookies() {
        val f = File(app.filesDir, "pdata/${profile.id}/cookie_import.json")
        if (!f.exists()) return
        runCatching {
            val o = org.json.JSONObject(f.readText()); val cm = CookieManager.getInstance()
            o.keys().forEach { origin -> o.getString(origin).split("; ").forEach { c -> cm.setCookie(origin, "$c; Path=/; Secure") } }
            cm.flush()
        }
        f.delete()
    }

    override fun onCleared() {
        tabs.toList().forEach { runCatching { it.webView.destroy() } }
        leak.destroy()
        proxy?.stop()
        if (tabs.any { it.incognito }) dropIncognitoProfile()
        Thread { contentCall("status", profile.id, android.os.Bundle().apply { putString("state", "stopped") }) }.start()
    }

    companion object { const val INCOGNITO = "incognito" }
}

/** Одноразовая «задача» запуска (например, сразу открыть проверку утечек). */
object SlotStartup { @Volatile var task: String? = null }
