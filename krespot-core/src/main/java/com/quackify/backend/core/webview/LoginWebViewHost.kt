/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __| '_ \ / _ \| __|
 * | |\  \ | |  __/\__ \ |_) | (_) | |_ 
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |              
 *                     |_|              
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.core.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.locale.AppLocale
import com.quackify.backend.core.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching
import java.io.ByteArrayInputStream
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

const val LOGIN_URL =
    "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
const val PLAYER_URL = "https://open.spotify.com/"

private val log = Logs.of(Logs.Module.WEBVIEW)
private const val SPOTIFY_ORIGIN = "https://open.spotify.com"
private const val ACCOUNTS_ORIGIN = "https://accounts.spotify.com"

private val LOGIN_PATH = Regex("^/(?:[a-zA-Z0-9]{2,8}(?:-[a-zA-Z0-9]{2,8})?/)?login/?$")

/** One main-frame failure surfaced to the login screen's error view. */
data class LoginWebError(
    val id: Long,
    val kind: Kind,
    val description: String,
    val failingUrl: String,
) {
    enum class Kind { OFFLINE, HTTP, SSL, GENERIC }

    /** True when the failure looks like a missing/flaky connection, which the
     * error view can auto-retry as soon as the network watchdog says we are back. */
    val causedByNetwork: Boolean get() = kind == Kind.OFFLINE
}

private val IDENTITY_HOSTS = setOf(
    "accounts.spotify.com",
    "www.spotify.com",
    "open.spotify.com",
    "login.app.spotify.com",
    "login.spotify.com",
)

private val CONTENT_CHARSET = Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE)

private val spotifyIdentityClient by lazy {
    OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val manager = cookieManagerOrNull() ?: return emptyList()
                val header = runCatching { manager.getCookie(url.toString()) }.getOrNull()
                if (header.isNullOrBlank()) return emptyList()
                return runCatching { Cookie.parseAll(url, Headers.headersOf("Cookie", header)) }
                    .getOrDefault(emptyList())
            }

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val manager = cookieManagerOrNull() ?: return
                for (cookie in cookies) {
                    runCatching { manager.setCookie(url.toString(), cookie.toString()) }
                }
                runCatching { manager.flush() }
            }
        })
        .build()
}

/** The webview stamps the flavor's applicationId into X-Requested-With on
 *  every request, and the accounts risk engine only accepts Spotify's own
 *  com.spotify.music — the exact reason login works only on the spotify
 *  flavor and fails on standard. Interception re-issues GETs with Spotify's
 *  package stamped in; POST bodies are not reachable from
 *  WebResourceRequest, so non-GETs keep flowing through the webview's own
 *  stack. Accept-Encoding is dropped so OkHttp negotiates its own and
 *  hands the body back already decompressed. */
private fun spotifyIdentityRequest(request: WebResourceRequest?): WebResourceResponse? {
    if (request == null) return null
    val url = request.url ?: return null
    val scheme = url.scheme ?: return null
    if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return null
    if (!request.method.equals("GET", ignoreCase = true)) return null
    if (url.host !in IDENTITY_HOSTS) return null
    val headers = request.requestHeaders.toMutableMap()
    headers["X-Requested-With"] = "com.spotify.music"
    headers.remove("Accept-Encoding")
    headers.remove("Cookie")
    val forwarded = Request.Builder()
        .url(url.toString())
        .apply { headers.forEach { (name, value) -> header(name, value) } }
        .build()
    val response = runCatching { spotifyIdentityClient.newCall(forwarded).execute() }.getOrNull()
        ?: return null
    try {
        if (response.isRedirect || response.code in 300..399) return null
        val payload = runCatching { response.body.bytes() }.getOrNull() ?: return null
        val contentType = response.header("Content-Type")
        val mime = contentType?.substringBefore(';') ?: "text/plain"
        val charset = contentType
            ?.let { CONTENT_CHARSET.find(it)?.groupValues?.get(1)?.trim('"') }
        // The response's own headers ride along. Only Content-Type used to
        // survive the hop, so every cross-origin check the login page makes —
        // its fonts on encore.scdn.co, the apresolve and consent fetches, the
        // recaptcha script — saw "No 'Access-Control-Allow-Origin' header"
        // and came back blocked. Hop-by-hop and body-describing headers stay
        // behind: OkHttp negotiated its own encoding and hands the body back
        // already decompressed, so the wire's length and encoding no longer
        // describe the stream being handed over.
        val carried = LinkedHashMap<String, String>()
        val raw = response.headers
        for (index in 0 until raw.size) {
            val name = raw.name(index)
            val kind = name.lowercase()
            if (kind == "content-length" || kind == "content-encoding" ||
                kind == "transfer-encoding" || kind == "connection" ||
                kind == "keep-alive" || kind == "te" || kind == "trailer" ||
                kind == "upgrade" || kind == "proxy-authenticate" ||
                kind == "proxy-authorization"
            ) continue
            carried[name] = (carried[name]?.plus(", ") ?: "") + raw.value(index)
        }
        if (!carried.containsKey("Content-Type")) carried["Content-Type"] = mime
        // An interceptor crash takes the whole app down with it — Chromium
        // re-throws the exception on the UI thread — so anything surprising
        // below degrades to null and the webview loads the request through
        // its own stack instead.
        return runCatching {
            WebResourceResponse(
                mime,
                charset,
                response.code,
                // HTTP/2 responses carry no reason phrase, but the webview
                // refuses an empty one — and never looks past the status
                // code, so a stand-in is free.
                response.message.ifBlank { "OK" },
                carried,
                ByteArrayInputStream(payload),
            )
        }.getOrNull()
    } finally {
        response.close()
    }
}

class LoginWebViewHost(val context: Context, private val startUrl: String = LOGIN_URL) {

    val container: FrameLayout = FrameLayout(context)

    /** The webviews run under a pinned en-US configuration whatever the app
     *  language is, so Spotify does not negotiate it into login/player URLs. */
    private val webContext: Context = AppLocale.loginContext(context)

    val webView: WebView = buildWebView(webContext, container)

    /** Whether the login scripts (the analytics neutralizer and the signup
     *  month picker) ride document-start; when the WebView provider does not
     *  support it, the page-start paths in both WebViewClients evaluate them
     *  instead. */
    private val loginScriptsAtDocumentStart = installLoginScripts(webView)

    private var tokenResult: CompletableDeferred<String>? = null

    @Volatile
    var onPlayerReached: (() -> Unit)? = null

    /** Fired on every navigation with whether system back has an earlier
     * page to walk to now (see [goBack]). */
    @Volatile
    var onBackAvailableChanged: ((Boolean) -> Unit)? = null

    /** Fired with a non-null [LoginWebError] when the main frame fails to load
     *  (no internet, HTTP error, bad certificate…) and with null as soon as a
     *  fresh navigation starts making progress again. The login screen renders
     *  its Spotify-style error view from this. */
    @Volatile
    var onError: ((LoginWebError?) -> Unit)? = null

    /** Fired with the main frame's load progress (0-100) throughout every
     *  navigation — the login screen draws its thin bottom bar from this. */
    @Volatile
    var onProgressChanged: ((Int) -> Unit)? = null

    private var errorSeq = 0L

    /** The last URL the main frame started loading; what retry reloads. */
    @Volatile
    private var lastMainFrameUrl: String = startUrl

    private fun notifyPlayerReached(url: String?) {
        if (url == null || !url.startsWith(SPOTIFY_ORIGIN)) return
        onPlayerReached?.invoke()
    }

    private fun isLoginPageUrl(url: String): Boolean {
        val uri = runSuspendCatching { Uri.parse(url) }.getOrNull() ?: return false
        if (uri.host?.lowercase() != "accounts.spotify.com") return false
        val path = uri.path ?: return false
        return LOGIN_PATH.matches(path)
    }

    /** Pages the signup month picker runs on: every accounts page, and the
     *  signup form itself when Spotify serves it from the www host. */
    private fun isSignupFormUrl(url: String): Boolean {
        val uri = runSuspendCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "accounts.spotify.com") return true
        if (host == "www.spotify.com") {
            return uri.path?.contains("signup", ignoreCase = true) == true
        }
        return false
    }

    private fun isGoogleAuthUrl(url: String?): Boolean {
        if (url == null) return false
        val uri = runSuspendCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (url.contains("/recaptcha") || host.contains("recaptcha") ||
            host.contains("gstatic.com") || host == "fonts.googleapis.com"
        ) return false
        return host == "accounts.google.com" ||
            host == "oauth2.googleapis.com" ||
            (host.endsWith(".google.com") && (url.contains("/o/oauth2") || url.contains("/signin") ||
                url.contains("/ServiceLogin"))) ||
            host == "accounts.youtube.com"
    }

    private fun notifyBackAvailable() {
        onBackAvailableChanged?.invoke(goBackAvailable())
    }

    /** The top-most popup (SSO window) when one is open, else null. */
    private fun topPopup(): WebView? {
        for (index in (0 until container.childCount).reversed()) {
            val child = container.getChildAt(index)
            if (child is WebView && child !== webView) return child
        }
        return null
    }

    private fun closePopup(popup: WebView) {
        log.i("back closed popup")
        container.removeView(popup)
        runSuspendCatching { popup.destroy() }
    }

    /** Whether system back would do anything inside the login webview. */
    fun goBackAvailable(): Boolean = topPopup() != null || webView.canGoBack()

    /**
     * System back for the login flow. A wrong turn (say, logging in with the
     * wrong Google account) walks the top-most webview — an SSO popup when
     * one is open — back through its history, closing the popup once its own
     * history runs out; the main webview goes back one page otherwise.
     *
     * Returns false when there is no earlier page left, so the caller can
     * fall back to its own back behavior (leave the login, exit the app).
     */
    fun goBack(): Boolean {
        val popup = topPopup()
        if (popup != null) {
            if (popup.canGoBack()) {
                log.i("back inside popup ${popup.url}")
                popup.goBack()
            } else {
                closePopup(popup)
            }
            notifyBackAvailable()
            return true
        }
        if (webView.canGoBack()) {
            log.i("back to ${webView.url}")
            webView.goBack()
            return true
        }
        return false
    }

    private val bridge = object {
        @JavascriptInterface
        fun token(value: String?) {
            log.i("bridge.token(len=${value?.length ?: 0})")
            tokenResult?.complete(value.orEmpty())
        }

        @JavascriptInterface
        fun name(value: String?) {
            log.i("bridge.name(${value?.take(40)})")
        }
    }

    init {
        AppLocale.pushLoginLocale()
        log.i("init stock login identity, desktop on the player")
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        webView.addJavascriptInterface(bridge, "AndLogin")
        LoginCodeRelay.install(webView)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? = spotifyIdentityRequest(request)

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                log.i("onPageStarted $url")
                if (url != null) {
                    lastMainFrameUrl = url
                    // A new navigation is under way: drop any error screen
                    // currently covering the webview so progress is visible.
                    onError?.invoke(null)
                }
                if (url == null) return
                resetDesktopUserAgent(view, url)
                if (url.startsWith(SPOTIFY_ORIGIN)) {
                    view?.evaluateJavascript(BrowserSpoof.CONTENT, null)
                }
                if (isGoogleAuthUrl(url)) {
                    view?.evaluateJavascript(BrowserSpoof.GOOGLE_CONTENT, null)
                }
                if (!loginScriptsAtDocumentStart) {
                    view?.evaluateJavascript(GaNeutralizer.CONTENT, null)
                    if (isSignupFormUrl(url)) {
                        view?.evaluateJavascript(SignupMonthPicker.CONTENT, null)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                log.i("onPageFinished $url progress=${view?.progress}")
                cookieManagerOrNull()?.flush()
                view?.evaluateJavascript(
                    """
                    document.querySelectorAll('a.fuckd').forEach(el => el.remove());
                    """.trimIndent(),
                    null
                )
                notifyPlayerReached(url)
                notifyBackAvailable()
                if (url != null && isPlayerUrl(url) && view != null &&
                    view.settings.userAgentString != EncoreAuth.DESKTOP_UA
                ) {
                    log.i("player reached with the stock user-agent, upgrading to desktop")
                    view.settings.userAgentString = EncoreAuth.DESKTOP_UA
                    view.reload()
                    return
                }
                if (url != null && isLoginPageUrl(url)) {
                    log.d("classic login pill fallback injected")
                    view?.evaluateJavascript(
                        ClassicLoginButton.content(context.getString(R.string.classic_login_button)),
                        null
                    )
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                log.d("history $url reload=$isReload")
                notifyPlayerReached(url)
                notifyBackAvailable()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame != true) return
                log.e("onReceivedError ${request.url} ${error?.errorCode} ${error?.description}")
                reportError(
                    kind = classify(error?.errorCode ?: WebViewClient.ERROR_UNKNOWN),
                    description = error?.description?.toString().orEmpty(),
                    url = request.url?.toString().orEmpty(),
                )
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request?.isForMainFrame != true) return
                log.e("onReceivedHttpError ${request.url} ${errorResponse?.statusCode}")
                reportError(
                    kind = LoginWebError.Kind.HTTP,
                    description = "HTTP ${errorResponse?.statusCode ?: 0}",
                    url = request.url?.toString().orEmpty(),
                )
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                log.e("onReceivedSslError ${error?.url} ${error?.primaryError}")
                // Only the main frame gets the custom error view; a broken
                // subresource keeps the previous behaviour (load cancelled).
                if (error != null && error.url == webView.url) {
                    reportError(
                        kind = LoginWebError.Kind.SSL,
                        description = "SSL ${error.primaryError}",
                        url = error.url,
                    )
                }
                super.onReceivedSslError(view, handler, error)
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgressChanged?.invoke(newProgress)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                log.i("onPermissionRequest ${request?.origin} ${request?.resources?.joinToString(",")}"
                )
                request?.grant(request.resources)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?,
            ): Boolean {
                log.i("onCreateWindow dialog=$isDialog gesture=$isUserGesture")
                val child = buildWebView(webContext, container)
                child.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? = spotifyIdentityRequest(request)

                    override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(v, url, favicon)
                        log.i("popup.onPageStarted $url")
                        if (url == null) return
                        resetDesktopUserAgent(v, url)
                        if (url.startsWith(SPOTIFY_ORIGIN)) {
                            v?.evaluateJavascript(BrowserSpoof.CONTENT, null)
                        }
                        if (isGoogleAuthUrl(url)) {
                            v?.evaluateJavascript(BrowserSpoof.GOOGLE_CONTENT, null)
                        }
                        if (!loginScriptsAtDocumentStart) {
                            v?.evaluateJavascript(GaNeutralizer.CONTENT, null)
                        }
                    }

                    override fun onPageFinished(v: WebView?, url: String?) {
                        super.onPageFinished(v, url)
                        log.i("popup.onPageFinished $url")
                    }

                    override fun doUpdateVisitedHistory(v: WebView?, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(v, url, isReload)
                        notifyBackAvailable()
                    }
                }
                child.webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(request: PermissionRequest?) {
                        log.i("popup.onPermissionRequest ${request?.origin} ${request?.resources?.joinToString(",")}"
                        )
                        request?.grant(request.resources)
                    }

                    override fun onCloseWindow(window: WebView?) {
                        log.i("popup.onCloseWindow")
                        container.removeView(window)
                        window?.destroy()
                    }
                }
                installSpoofScripts(child)
                installLoginScripts(child)
                LoginCodeRelay.install(child)
                NetworkTap.install(child, context)
                container.addView(
                    child,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                (resultMsg?.obj as? WebView.WebViewTransport)?.webView = child
                resultMsg?.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (window !== webView) {
                    log.i("onCloseWindow popup")
                    container.removeView(window)
                    window?.destroy()
                }
            }
        }
        installSpoofScripts(webView)
        NetworkTap.install(webView, context)
        if (isPlayerUrl(startUrl)) {
            webView.settings.userAgentString = EncoreAuth.DESKTOP_UA
        }
        log.i("loading $startUrl")
        webView.loadUrl(startUrl)
    }

    fun load(url: String) {
        resetDesktopUserAgent(webView, url)
        if (webView.url == url) {
            log.i("load skipped, already at $url")
            return
        }
        log.i("load $url (from ${webView.url})")
        webView.loadUrl(url)
    }

    /** Reloads the last page the main frame was on — what the error view's
     * retry button (and the auto-refresh once connectivity returns) calls. */
    fun retryLoad() {
        val target = lastMainFrameUrl.ifBlank { startUrl }
        log.i("retryLoad $target")
        resetDesktopUserAgent(webView, target)
        onError?.invoke(null)
        webView.loadUrl(target)
    }

    /** The login screen's reload door: drops the WebView cache — RAM and
     *  disk files both, the one call is app-wide so the login popups are
     *  covered too — and then reloads the page the main frame was on, so a
     *  page that keeps misbehaving can be cured without leaving the flow.
     *  Cookies and the login itself survive; only the cached files go. */
    fun clearCacheAndReload() {
        log.i("clearCacheAndReload ${lastMainFrameUrl.ifBlank { startUrl }}")
        webView.clearCache(true)
        retryLoad()
    }

    private fun reportError(kind: LoginWebError.Kind, description: String, url: String) {
        val error = LoginWebError(
            id = ++errorSeq,
            kind = kind,
            description = description,
            failingUrl = url.ifBlank { lastMainFrameUrl },
        )
        onError?.invoke(error)
    }

    /** DNS/connect/timeout/io failures are treated as "offline" so the error
     * view can refresh by itself the moment the network watchdog says we are
     * back online; anything else becomes the generic failure screen. */
    private fun classify(code: Int): LoginWebError.Kind = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP,
        WebViewClient.ERROR_CONNECT,
        WebViewClient.ERROR_TIMEOUT,
        WebViewClient.ERROR_IO,
        -> LoginWebError.Kind.OFFLINE
        else -> LoginWebError.Kind.GENERIC
    }

    val isOnPlayer: Boolean
        get() = webView.url?.startsWith(SPOTIFY_ORIGIN) == true

    suspend fun awaitPlayerLoaded(timeoutMs: Long = 15_000): Boolean {
        log.i("awaitPlayerLoaded url=${webView.url} progress=${webView.progress}")
        if (isOnPlayer && webView.progress >= 100) {
            log.i("awaitPlayerLoaded already loaded")
            return true
        }
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (isOnPlayer && webView.progress >= 100) {
                log.i("awaitPlayerLoaded ready after ${timeoutMs - (deadline - SystemClock.uptimeMillis())} ms")
                return true
            }
            delay(150)
        }
        log.w("awaitPlayerLoaded TIMEOUT url=${webView.url} progress=${webView.progress}")
        return isOnPlayer
    }

    suspend fun readToken(): String? {
        log.i("readToken on ${webView.url}")
        readSessionToken()?.let { return it }
        tokenResult?.cancel()
        val gate = CompletableDeferred<String>()
        tokenResult = gate
        webView.evaluateJavascript(
            """
            (function(){
                var done = false;
                function send(v){ if(!done){ done = true; AndLogin.token(v || ''); } }
                try {
                    fetch('/get_access_token?reason=transport&productType=web_player', {credentials:'include'})
                        .then(function(r){ return r.text(); })
                        .then(function(t){ send(t); })
                        .catch(function(e){ send(''); });
                } catch(e) { send(''); }
                setTimeout(function(){ send(''); }, 7000);
            })();
            """.trimIndent(),
        ) { raw -> log.d("readToken js=$raw") }
        val raw = withTimeoutOrNull(9_000) { gate.await() }
        if (raw.isNullOrBlank()) {
            log.w("readToken empty")
            return null
        }
        val json = runSuspendCatching { JSONObject(raw) }.getOrNull()
        if (json == null) {
            log.w("readToken not-json ${raw.replace("\n", " ").take(120)}")
            return null
        }
        val anonymous = json.optBoolean("isAnonymous", false)
        val token = json.optString("accessToken")
        log.i("readToken anonymous=$anonymous tokenLen=${token.length}")
        return token.takeIf { it.isNotBlank() && !anonymous }
    }

    data class DomUser(
        val name: String,
        val avatarUrl: String,
        val isGuest: Boolean,
    )

    suspend fun readUser(attempts: Int = 8): DomUser? {
        repeat(attempts) { i ->
            val user = readUserOnce()
            if (user != null) return user
            log.d("readUser attempt ${i + 1}/$attempts: widget not there yet")
            delay(300)
        }
        return null
    }

    private suspend fun readUserOnce(): DomUser? {
        val raw = evalString(READ_USER_JS)
        if (raw.isNullOrBlank()) {
            log.w("readUser empty")
            return null
        }
        val json = runSuspendCatching { JSONObject(raw) }.getOrNull()
        if (json == null) {
            log.w("readUser not-json ${raw.take(120)}")
            return null
        }
        val name = json.optString("name").trim()
        val avatar = json.optString("avatar")
        val guest = json.optBoolean("guest", false)
        val title = json.optString("title")
        val bodyLen = json.optInt("bodyLen", -1)
        val error = json.optString("error")
        log.i("readUser name='$name' avatar=${avatar.isNotBlank()} guest=$guest " +
                "title='$title' bodyLen=$bodyLen err=$error"
        )
        if (name.isBlank() && !guest) return null
        return DomUser(name, avatar, guest)
    }

    data class Session(
        val token: String,
        val expiresAtMs: Long,
        val anonymous: Boolean,
    ) {
        val ttlMs: Long get() = if (expiresAtMs <= 0L) -1L else expiresAtMs - System.currentTimeMillis()
    }

    suspend fun readSession(): Session? {
        val raw = evalString(SESSION_JS) ?: return null
        if (raw.isBlank()) {
            log.i("readSession: no #session script")
            return null
        }
        val json = runSuspendCatching { JSONObject(raw) }.getOrNull() ?: return null
        val anonymous = json.optBoolean("anon", false)
        val token = json.optString("token")
        val exp = json.optLong("exp", 0L)
        val ttl = if (exp <= 0L) -1L else exp - System.currentTimeMillis()
        log.i("readSession anonymous=$anonymous tokenLen=${token.length} exp=$exp ttl=${ttl / 1000}s"
        )
        if (token.isBlank() || anonymous) return null
        return Session(token = token, expiresAtMs = exp, anonymous = anonymous)
    }

    suspend fun readSessionToken(): String? = readSession()?.token

    private fun isPlayerUrl(url: String?): Boolean = url?.startsWith(SPOTIFY_ORIGIN) == true

    private fun resetDesktopUserAgent(view: WebView?, url: String?) {
        if (view == null || url == null || isPlayerUrl(url)) return
        if (view.settings.userAgentString != EncoreAuth.DESKTOP_UA) return
        log.i("user-agent stock for $url")
        view.settings.userAgentString = null
    }

    private suspend fun evalString(js: String): String? = withTimeoutOrNull(2_000) {
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(js) { raw ->
                val value = runSuspendCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                if (cont.isActive) cont.resume(value)
            }
        }
    }

    fun destroy() {
        log.i("destroy")
        try {
            webView.removeJavascriptInterface("AndLogin")
            webView.stopLoading()
            for (index in (0 until container.childCount).reversed()) {
                val popup = container.getChildAt(index)
                if (popup is WebView && popup !== webView) {
                    container.removeViewAt(index)
                    runSuspendCatching { popup.destroy() }
                }
            }
            container.removeAllViews()
            webView.destroy()
        } catch (_: Exception) {
        }
        AppLocale.popLoginLocale()
    }

    private fun installSpoofScripts(view: WebView) {
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        log.i("installSpoofScripts supported=$supported")
        if (!supported) return
        runSuspendCatching {
            WebViewCompat.addDocumentStartJavaScript(view, BrowserSpoof.CONTENT, setOf(SPOTIFY_ORIGIN))
        }.onFailure { log.e("installSpoofScripts failed", it) }
    }

    /**
     * The login flow's own scripts: the analytics neutralizer across the
     * accounts and player origins, and the signup month picker on the
     * accounts and www signup origins. Returns whether document-start
     * registration held — when it cannot, both WebViewClients evaluate the
     * scripts from onPageStarted instead (the popup skips the picker: its
     * windows are SSO forms, never the signup page).
     */
    private fun installLoginScripts(view: WebView): Boolean {
        val neutralizer = GaNeutralizer.install(view, setOf(ACCOUNTS_ORIGIN, SPOTIFY_ORIGIN))
        val picker = SignupMonthPicker.install(view)
        log.i("installLoginScripts neutralizer=$neutralizer picker=$picker")
        return neutralizer && picker
    }

    companion object {
        private val SESSION_JS = """
            (function(){
                try {
                    var el = document.getElementById('session');
                    if (el) {
                        var j = JSON.parse(el.textContent || '{}');
                        if (j.accessToken) {
                            return JSON.stringify({
                                token: j.accessToken,
                                anon: !!j.isAnonymous,
                                exp: j.accessTokenExpirationTimestampMs || 0
                            });
                        }
                    }
                    var scripts = document.getElementsByTagName('script');
                    for (var i = 0; i < scripts.length; i++) {
                        var t = scripts[i].textContent || '';
                        if (t.indexOf('accessToken') < 0) continue;
                        var m = t.match(/"accessToken"\s*:\s*"([A-Za-z0-9\-_\.]+)"/);
                        if (!m) continue;
                        var e = t.match(/"accessTokenExpirationTimestampMs"\s*:\s*(\d+)/);
                        return JSON.stringify({
                            token: m[1],
                            anon: false,
                            exp: e ? parseInt(e[1], 10) : 0
                        });
                    }
                    return '';
                } catch(e) { return ''; }
            })()
        """.trimIndent()

        private val READ_USER_JS = """
            (function(){
                try {
                    var title = document.title || '';
                    var bodyLen = document.body ? document.body.innerText.length : -1;
                    var link = document.querySelector('[data-testid="user-widget-link"]');
                    if (!link) {
                        var guest = document.querySelector('[data-testid="login-button"]')
                            || document.querySelector('[data-testid="signup-button"]');
                        return JSON.stringify({ name: '', avatar: '', guest: !!guest, title: title, bodyLen: bodyLen });
                    }
                    var name = (link.getAttribute('aria-label') || link.innerText || '').trim();
                    var img = link.querySelector('img');
                    var avatar = img ? img.src : '';
                    if (!avatar) {
                        var styled = link.querySelector('[style*="background-image"]');
                        if (styled) {
                            var bg = getComputedStyle(styled).backgroundImage || '';
                            var m = bg.match(/url\(["']?(.*?)["']?\)/);
                            if (m) avatar = m[1];
                        }
                    }
                    return JSON.stringify({ name: name, avatar: avatar || '', guest: false, title: title, bodyLen: bodyLen });
                } catch(e) {
                    return JSON.stringify({ name: '', avatar: '', guest: false, error: String(e) });
                }
            })()
        """.trimIndent()

        @SuppressLint("SetJavaScriptEnabled")
        private fun buildWebView(context: Context, parent: ViewGroup): WebView {
            val view = WebView(context)
            cookieManagerOrNull()?.let { manager ->
                manager.setAcceptCookie(true)
                manager.setAcceptThirdPartyCookies(view, true)
            }
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // The stock user-agent must stay for the auth flow: the webview
                // always stamps its own client hints and x-requested-with onto
                // every request, and a spoofed UA contradicts them into a bot
                // signature the accounts risk engine rejects.
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(
                        this,
                        emptySet<String>(),
                    )
                }
            }
            view.setBackgroundColor(0xFF000000.toInt())
            return view
        }
    }
}
