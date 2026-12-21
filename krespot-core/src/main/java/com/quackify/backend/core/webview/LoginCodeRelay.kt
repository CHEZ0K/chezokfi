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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * Spotify's accounts risk engine rejects /login/code/send and /login/password
 * POSTs made by the WebView's own network stack, so this relay intercepts
 * those calls in JavaScript at document-start, re-issues them through OkHttp
 * wearing desktop Edge headers built from the runtime Chromium version,
 * syncs the response cookies back into the CookieManager, and hands the
 * body to the page as if the request had never left it.
 */
object LoginCodeRelay {
    private val log = Logs.of(Logs.Module.WEBVIEW)

    private const val ACCOUNTS_ORIGIN = "https://accounts.spotify.com"
    private const val LOGIN_REFERER =
        "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
    private val CHROME_VERSION = Regex("Chrome/([0-9]+(?:\\.[0-9]+)*)")

    @Volatile
    private var chromeFullVersion = "150.0.0.0"
    private val chromeMajorVersion: String get() = chromeFullVersion.substringBefore(".")

    private val edgeSecChUa: String
        get() = "\"Not A;Brand\";v=\"99\", \"Chromium\";v=\"$chromeMajorVersion\", \"Microsoft Edge\";v=\"$chromeMajorVersion\""

    private val edgeLoginUa: String
        get() = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeFullVersion Safari/537.36 Edg/$chromeFullVersion"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun install(view: WebView) {
        resolveRuntimeChrome(view.context.applicationContext)
        view.addJavascriptInterface(Bridge(view), "AndCodeRelay")
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            log.w("document-start unsupported, code send stays in-page")
            return
        }
        runSuspendCatching {
            WebViewCompat.addDocumentStartJavaScript(view, JS, setOf(ACCOUNTS_ORIGIN))
            log.i("code relay installed on $ACCOUNTS_ORIGIN")
        }.onFailure { log.e("code relay install failed", it) }
    }

    private fun resolveRuntimeChrome(context: Context) {
        val ua = runSuspendCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        val full = ua?.let { CHROME_VERSION.find(it)?.groupValues?.get(1) }
        if (full != null) {
            chromeFullVersion = full
            log.i("relay persona aligned with runtime chromium $full")
        }
    }

    class Bridge(view: WebView) {
        private val main = Handler(Looper.getMainLooper())
        private val target = WeakReference(view)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @JavascriptInterface
        fun send(request: String) {
            val o = runCatching { JSONObject(request) }.getOrElse {
                log.w("relay payload not json: ${request.take(120)}")
                return
            }
            val url = o.optString("url")
            val body = o.optString("body")
            val callback = o.optString("callback")
            val reqContentType = o.optString("contentType").ifBlank {
                if (body.trimStart().startsWith("{")) "application/json" else "application/x-www-form-urlencoded"
            }
            if (url.isBlank() || body.isBlank() || callback.isBlank()) return

            log.i("relay taking over $url (contentType: $reqContentType)")
            scope.launch {
                val outcome = try {
                    val mediaType = reqContentType.toMediaTypeOrNull()
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .post(body.toRequestBody(mediaType))

                    headers(url, reqContentType).forEach { (k, v) ->
                        reqBuilder.header(k, v)
                    }

                    httpClient.newCall(reqBuilder.build()).execute().use { raw ->
                        val code = raw.code
                        val text = raw.body.string()
                        log.i("relay response $code (${text.length} chars)")

                        runCatching {
                            val cm = cookieManagerOrNull()
                            if (cm != null) {
                                raw.headers("Set-Cookie").forEach { cookieHeader ->
                                    cm.setCookie(url, cookieHeader)
                                    cm.setCookie("https://open.spotify.com", cookieHeader)
                                    cm.setCookie("https://spotify.com", cookieHeader)
                                }
                                cm.flush()
                            }
                        }.onFailure { log.w("failed syncing set-cookie headers", it) }

                        JSONObject().put("status", code).put("body", text)
                    }
                } catch (t: Throwable) {
                    log.w("relay request failed: ${t.message}")
                    JSONObject().put("status", 0).put("body", "")
                }

                val script = "try{window.$callback($outcome);}catch(e){}"
                main.post {
                    val v = target.get()
                    if (v == null) {
                        log.w("webview gone before answer")
                        return@post
                    }
                    runCatching { v.evaluateJavascript(script, null) }
                }
            }
        }
    }

    private fun headers(url: String, contentType: String): Map<String, String> = mapOf(
        "accept" to "application/json",
        "accept-language" to "en-US,en;q=0.9",
        "cache-control" to "no-cache",
        "content-type" to contentType,
        "cookie" to (cookieManagerOrNull()?.getCookie(url).orEmpty()),
        "origin" to ACCOUNTS_ORIGIN,
        "pragma" to "no-cache",
        "priority" to "u=1, i",
        "referer" to LOGIN_REFERER,
        "sec-ch-ua" to edgeSecChUa,
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Windows\"",
        "sec-fetch-dest" to "empty",
        "sec-fetch-mode" to "cors",
        "sec-fetch-site" to "same-origin",
        "user-agent" to edgeLoginUa,
        "x-csrf-token" to cookieValue(ACCOUNTS_ORIGIN, "sp_sso_csrf_token"),
    )

    private fun cookieValue(url: String, name: String): String =
        cookieManagerOrNull()?.getCookie(url)
            ?.split(";")
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            .orEmpty()

    private val JS = """
        (function(){
            if (window.__codeRelay) return;
            window.__codeRelay = 1;

            function abs(u){
                try { return new URL(String(u), location.href).href; }
                catch(e) { return String(u); }
            }

            function isRelayed(u){
                try {
                    var url = new URL(String(u), location.href);
                    if (url.origin !== 'https://accounts.spotify.com') return false;
                    var p = url.pathname;
                    return p === '/login/code/send' || p.endsWith('/login/code/send') ||
                           p === '/login/password' || p.endsWith('/login/password');
                } catch(e) { return false; }
            }

            function makeResponse(ours){
                return new Response(ours.body, {
                    status: ours.status,
                    statusText: '',
                    headers: { 'content-type': 'application/json' }
                });
            }

            var of = window.fetch;
            if (of) {
                window.fetch = function(input, init){
                    var url = abs(typeof input === 'string' ? input : (input && input.url) || '');
                    var method = (init && init.method) || (input && input.method) || 'GET';
                    var body = (init && typeof init.body === 'string') ? init.body :
                               (init && init.body && typeof init.body.toString === 'function' ? init.body.toString() : '');
                    if (!isRelayed(url) || method.toUpperCase() !== 'POST' ||
                        !window.AndCodeRelay || !body) {
                        return of.apply(this, arguments);
                    }
                    var ct = '';
                    if (init && init.headers) {
                        if (typeof init.headers.get === 'function') ct = init.headers.get('content-type') || '';
                        else ct = init.headers['content-type'] || init.headers['Content-Type'] || '';
                    }
                    var cb = '__qr' + Math.floor(Math.random() * 1e9);
                    return new Promise(function(resolve, reject){
                        window[cb] = function(ours){
                            delete window[cb];
                            try {
                                if (ours.status <= 0) reject(new TypeError('network error'));
                                else resolve(makeResponse(ours));
                            } catch(e) { reject(e); }
                        };
                        try {
                            window.AndCodeRelay.send(JSON.stringify({
                                url: url, body: body, contentType: ct, callback: cb
                            }));
                        } catch(e) {
                            delete window[cb];
                            reject(e);
                        }
                    });
                };
            }

            var XP = XMLHttpRequest.prototype;
            var xo = XP.open, xs = XP.send, xsh = XP.setRequestHeader;
            XP.open = function(m, u){
                this.__qrSend = isRelayed(u) && String(m).toUpperCase() === 'POST' && !!window.AndCodeRelay;
                this.__qrUrl = abs(u);
                this.__qrHeaders = {};
                return xo.apply(this, arguments);
            };
            XP.setRequestHeader = function(k, v){
                if (this.__qrHeaders) this.__qrHeaders[String(k).toLowerCase()] = String(v);
                return xsh.apply(this, arguments);
            };
            XP.send = function(b){
                if (!this.__qrSend || typeof b !== 'string') return xs.apply(this, arguments);
                var self = this;
                var ct = (self.__qrHeaders && self.__qrHeaders['content-type']) || '';
                var cb = '__qr' + Math.floor(Math.random() * 1e9);
                window[cb] = function(ours){
                    delete window[cb];
                    try {
                        Object.defineProperty(self, 'readyState', { value: 4, configurable: true });
                        Object.defineProperty(self, 'status', { value: ours.status, configurable: true });
                        Object.defineProperty(self, 'responseText', { value: ours.body, configurable: true });
                        Object.defineProperty(self, 'response', { value: ours.body, configurable: true });
                        self.dispatchEvent(new Event('readystatechange'));
                        if (ours.status <= 0) {
                            self.dispatchEvent(new ProgressEvent('error'));
                        } else {
                            self.dispatchEvent(new Event('load'));
                        }
                        self.dispatchEvent(new Event('loadend'));
                    } catch(e) {}
                };
                try {
                    window.AndCodeRelay.send(JSON.stringify({
                        url: self.__qrUrl, body: b, contentType: ct, callback: cb
                    }));
                } catch(e) {
                    delete window[cb];
                    xs.apply(this, arguments);
                }
            };
        })();
    """.trimIndent()
}
