package com.quackify.compose.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.quackify.backend.core.webview.GaNeutralizer
import com.quackify.compose.R
import com.quackify.compose.sheets.WebViewReloadSheet
import com.quackify.compose.theme.EncoreColors

/**
 * Reads the session credential out of a finished sign-in by dropping a same-
 * origin frame onto the page and reading the store through it.
 *
 * The frame is not decoration: the page takes the store away from the
 * top-level window once its client boots, precisely so a snippet like this
 * cannot read it, but a fresh child frame still gets an untouched handle on
 * the same data. `alert` is the way out because it needs no script bridge —
 * the string arrives in [WebChromeClient.onJsAlert].
 *
 * An empty string rather than a thrown error on a miss matters: the caller
 * retries, and a snippet that dies silently would leave this screen waiting
 * forever.
 */
private const val TOKEN_PROBE = """
    (function () {
      try {
        var frame = document.createElement('iframe');
        document.body.appendChild(frame);
        var token = frame.contentWindow.localStorage.token;
        document.body.removeChild(frame);
        alert(token ? token.slice(1, -1) : '');
      } catch (e) {
        alert('');
      }
    })()
"""

/** The store only holds the credential once the client has finished booting. */
private const val MAX_PROBES = 12
private const val PROBE_RETRY_MS = 500L

/** The only origin the Discord sign-in flow lives on. */
private const val DISCORD_ORIGIN = "https://discord.com"

/** Marks a WebView as an "Android Browser 4.0" the page refuses to serve. */
private val WEBVIEW_UA_TOKEN = Regex("""Version/\d+(\.\d+)*\s*""")

private val FALLBACK_UA =
    "Mozilla/5.0 (Linux; Android 14; SM-S921U; Build/UP1A.231005.007) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36"

internal fun presenceUserAgent(platformUa: String?): String {
    val stripped = platformUa
        ?.replace("; wv", "")
        ?.replace(WEBVIEW_UA_TOKEN, "")
        ?.replace("  ", " ")
        ?.trim()
    return stripped?.takeIf { it.contains("Chrome/") } ?: FALLBACK_UA
}

/** True once the page has left the sign-in flow, so the credential is worth reading. */
private fun pastSignIn(url: String?): Boolean =
    url != null &&
        url.startsWith("https://discord.com/") &&
        !url.contains("/login") &&
        !url.contains("/register")

/**
 * In-app sign-in for the listening-presence link.
 *
 * The real page handles authentication — passkeys, 2FA, the lot. Once it
 * leaves the sign-in flow this lifts the session credential out of it and
 * hands it to [onLinked] exactly once. There is no third-party scope that
 * lets an app set a profile card, so the session's own credential is the
 * only key that works; it goes straight into the private link store and is
 * never sent anywhere but back to the service it came from.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PresenceLoginScreen(
    onLinked: (token: String) -> Unit,
    onClose: () -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    // The thin bottom bar's driver: the page's own 0-100 load progress,
    // straight from the webview's chrome client. Starts at 100 so a bar
    // never flashes before a navigation begins.
    var pageProgress by remember { mutableStateOf(100) }
    // The reload door: a native reload button over the page's own chrome,
    // asking its question in a sheet before the cache goes and the page
    // loads fresh — the same door the login webview wears.
    var reloadSheetOpen by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = EncoreColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.presence_link_account),
                        color = EncoreColors.TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                R.drawable.encore_icon_x_24
                            ),
                            contentDescription = stringResource(R.string.close),
                            tint = EncoreColors.TextPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { reloadSheetOpen = true }) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                R.drawable.encore_icon_reload_24
                            ),
                            contentDescription = stringResource(R.string.webview_reload),
                            tint = EncoreColors.TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EncoreColors.Background
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        // A WebView Compose hands over with WRAP_CONTENT makes
                        // Chromium force a zero layout height: the page sizes
                        // itself off a 100% chain that then collapses, and a
                        // fully populated DOM paints nothing. Match-parent both
                        // ways keeps the chain intact.
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = presenceUserAgent(settings.userAgentString)

                        // The page's trackers never see the sign-in: the
                        // neutralizer stands at document-start when the
                        // WebView provider allows it, and the page-start
                        // path in the client below takes over when it
                        // cannot.
                        val gaAtDocumentStart =
                            GaNeutralizer.install(this, setOf(DISCORD_ORIGIN))

                        var captured = false
                        var probes = 0

                        fun probe() {
                            if (captured) return
                            if (probes >= MAX_PROBES) return
                            probes++
                            evaluateJavascript(TOKEN_PROBE, null)
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: Bitmap?,
                            ) {
                                if (!gaAtDocumentStart) {
                                    view?.evaluateJavascript(GaNeutralizer.CONTENT, null)
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                url: String,
                            ): Boolean {
                                if (pastSignIn(url)) probe()
                                return false
                            }

                            /** Also fires for pushState routing after login. */
                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                url: String?,
                                isReload: Boolean,
                            ) {
                                if (pastSignIn(url)) probe()
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                canGoBack = view?.canGoBack() == true
                                if (pastSignIn(url)) probe()
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                            }

                            override fun onJsAlert(
                                view: WebView,
                                url: String,
                                message: String,
                                result: JsResult,
                            ): Boolean {
                                result.confirm()
                                if (captured) return true

                                val token = message.takeUnless {
                                    it.isBlank() || it == "null" || it == "undefined"
                                }
                                if (token == null) {
                                    // Client still booting; the key is not in yet.
                                    view.postDelayed({ probe() }, PROBE_RETRY_MS)
                                    return true
                                }

                                captured = true
                                view.visibility = android.view.View.GONE
                                onLinked(token)
                                return true
                            }
                        }

                        webView = this
                        loadUrl("https://discord.com/login")
                    }
                },
            )

            // A thin green strip along the very bottom of the screen while
            // the page is still coming in — the same loading tell the login
            // webview wears.
            val webProgress by animateFloatAsState(
                targetValue = pageProgress / 100f,
                animationSpec = tween(durationMillis = 240),
                label = "presenceWebProgress",
            )
            if (pageProgress < 100) {
                LinearProgressIndicator(
                    progress = { webProgress },
                    color = EncoreColors.Green,
                    trackColor = Color.Transparent,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }
        }
    }

    if (reloadSheetOpen) {
        WebViewReloadSheet(
            onConfirm = {
                // The cache is app-wide, so the one call covers the page
                // and everything this app hosts; the reload re-runs the
                // probe, and a credential already captured stays so.
                webView?.clearCache(true)
                webView?.reload()
            },
            onDismiss = { reloadSheetOpen = false }
        )
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }
}
