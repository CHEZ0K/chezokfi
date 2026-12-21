package com.quackify.compose.screens

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.auth.LoginFlow
import com.quackify.backend.core.webview.LoginWebError
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.encoreCardSurface
import com.quackify.compose.util.rememberIsOffline
import com.quackify.backend.core.webview.LOGIN_URL
import com.quackify.backend.core.webview.LoginWebViewHost
import com.quackify.backend.core.webview.PLAYER_URL
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncoreProfileAvatar
import com.quackify.compose.sheets.WebViewReloadSheet
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import com.quackify.backend.core.log.Logs
import com.quackify.compose.R
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.LOGIN)

private sealed interface Resolve {
    data class Ok(val account: EncoreAuth.Account) : Resolve
    data object Guest : Resolve
    data object NotReady : Resolve
}

/**
 * the account behind it and hands it to [onLoggedIn].
 *
 * When signing into an *additional* account, pass [isDuplicateAccount]: the
 * moment the resolved account matches one already saved on this device the
 * login is refused and [onDuplicateLogin] fires instead — the same account
 * cannot be added twice.
 *
 * [savedAccounts] with [onSwitchAccount] covers the other way in: when the
 * active session lapses and this screen appears uninvited, the accounts
 * still saved on the device (minus the one that just lapsed) are offered as
 * one-tap chips at the bottom, so a second signed-in account is reachable
 * without typing anything. The switch itself is the caller's to verify —
 * a saved snapshot can be as dead as the session that lapsed.
 *
 * [onOpenSettings], when provided and no account is saved on the device,
 * surfaces a native settings shortcut over the webview's top-left corner:
 * on a fresh install it is the only road into the debug door's sp_dc sign-in
 * before any login exists.
 *
 * System back walks the webview back through its history first (a wrong
 * Google account pick goes back to the chooser instead of restarting the
 * flow). Only when no earlier page is left does [onBackExhausted] run; when
 * it is null the login is left the ordinary way (back out of the app).
 */
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    isDuplicateAccount: ((EncoreAuth.Account) -> Boolean)? = null,
    onDuplicateLogin: ((EncoreAuth.Account) -> Unit)? = null,
    onBackExhausted: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    savedAccounts: List<EncoreAuth.Account> = emptyList(),
    onSwitchAccount: ((EncoreAuth.Account) -> Unit)? = null,
) {

    val context = LocalContext.current
    val settingsShortcutAllowed = remember {
        onOpenSettings != null && EncoreAuth.savedAccounts(context).isEmpty()
    }
    // The reload door: opened by the native button over the webview's
    // top-right corner, asking its question in a sheet before the cache
    // goes and the page reloads fresh.
    var reloadSheetOpen by remember { mutableStateOf(false) }
    var webviewAttempts by remember { mutableStateOf(0) }
    val host = remember(webviewAttempts) {
        runSuspendCatching { LoginWebViewHost(context) }.getOrElse { t ->
            log.w("login webview unusable: ${t.cause?.message ?: t.message}")
            null
        }
    }
    if (host == null) {
        WebViewUnavailableScreen(onRetry = { webviewAttempts++ })
        return
    }
    var splash by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var webError by remember { mutableStateOf<LoginWebError?>(null) }
    // The thin bottom bar's driver: the page's own 0-100 load progress,
    // straight from the webview's chrome client. Starts at 100 so a bar
    // never flashes before a navigation begins.
    var pageProgress by remember { mutableIntStateOf(100) }
    val navSignal = remember { Channel<Unit>(Channel.CONFLATED) }
    val webAlpha by animateFloatAsState(
        targetValue = if (splash) 0f else 1f,
        animationSpec = tween(
            durationMillis = if (splash) 200 else 320,
            easing = if (splash) FastOutLinearInEasing else LinearOutSlowInEasing,
        ),
        label = "webviewAlpha",
    )

    DisposableEffect(Unit) {
        host.onPlayerReached = { navSignal.trySend(Unit) }
        host.onBackAvailableChanged = { canGoBack = it }
        host.onError = { webError = it }
        host.onProgressChanged = { pageProgress = it }
        canGoBack = host.goBackAvailable()
        pageProgress = host.webView.progress
        onDispose {
            host.onPlayerReached = null
            host.onBackAvailableChanged = null
            host.onError = null
            host.onProgressChanged = null
            host.destroy()
        }
    }

    BackHandler {
        if (onBackExhausted != null) {
            onBackExhausted()
        } else {
            log.i("login back exhausted, leaving the app")
            (context as? Activity)?.finish()
        }
    }
    BackHandler(enabled = canGoBack) {
        host.goBack()
    }

    // The network watchdog drives the error screen: while the failure looks
    // like a dead connection the retry waits for the internet to come back,
    // and the moment it does the page refreshes by itself.
    val offline = rememberIsOffline().value
    var autoRetries by remember { mutableIntStateOf(0) }
    LaunchedEffect(offline, webError) {
        val error = webError ?: return@LaunchedEffect
        if (!error.causedByNetwork || offline || autoRetries >= 3) return@LaunchedEffect
        autoRetries++
        log.i("webview failed while the network looks fine or just returned, auto-refresh #$autoRetries")
        // Give the radio a beat to settle before redialing.
        delay(800)
        if (webError?.id == error.id) {
            webError = null
            host.retryLoad()
        }
    }
    val retryWeb: () -> Unit = {
        autoRetries = 0
        webError = null
        host.retryLoad()
    }

    LaunchedEffect(Unit) {
        log.i("poll loop started")
        var first = true
        var busy = false
        var lastSpDc = ""
        var lastTryAt = 0L
        var rescues = 0
        while (isActive) {
            if (!first) withTimeoutOrNull(1500) { navSignal.receive() }
            first = false
            if (busy) continue
            if (!host.isOnPlayer) {
                if (splash) log.i("left the player, hiding splash")
                splash = false
                continue
            }
            val cookies = EncoreAuth.captureCookies(context)
            val spDc = cookies?.let { EncoreAuth.spDcOf(it) }.orEmpty()
            if (spDc.isBlank()) continue

            val now = SystemClock.elapsedRealtime()
            if (spDc == lastSpDc && now - lastTryAt < 4000) continue
            lastSpDc = spDc
            lastTryAt = now

            log.i("resolving url=${host.webView.url} sp_dc len=${spDc.length}")
            busy = true
            splash = true
            val started = SystemClock.elapsedRealtime()
            val result = withTimeoutOrNull(30_000) {
                resolveAccount(host, spDc) { log.i(it) }
            } ?: Resolve.NotReady
            busy = false

            when (result) {
                is Resolve.Ok -> {
                    log.i("resolved '${result.account.name}' in ${SystemClock.elapsedRealtime() - started}ms")
                    if (isDuplicateAccount != null && isDuplicateAccount(result.account)) {
                        log.w("login refused: '${result.account.name}' (${result.account.id}) is already saved here")
                        onDuplicateLogin?.invoke(result.account)
                        return@LaunchedEffect
                    }
                    EncoreAuth.saveLogin(context, cookies!!, result.account)
                    val userId = EncoreAuth.userId(context)
                    log.i("account id resolved='$userId'")
                    LoginFlow.harvest(context, log = { log.i(it) })
                    onLoggedIn()
                    return@LaunchedEffect
                }

                Resolve.Guest -> {
                    log.w("guest session on the player, reopening login")
                    splash = false
                    host.load(LOGIN_URL)
                }

                Resolve.NotReady -> {
                    log.w("not ready (${SystemClock.elapsedRealtime() - started}ms)")
                    if (rescues < 2 && ++rescues == 2) {
                        log.w("giving up on the player, reopening login")
                        splash = false
                        host.load(LOGIN_URL)
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .animatedStatusBarsPadding()
                .alpha(webAlpha),
            factory = { host.container },
        )

        // A thin green strip along the very bottom of the screen while the
        // page is still coming in — the webview's own loading state made
        // visible. The error view covers the page while it owns the screen,
        // so the strip stands down for it.
        val webProgress by animateFloatAsState(
            targetValue = pageProgress / 100f,
            animationSpec = tween(durationMillis = 240),
            label = "webProgress",
        )
        if (webError == null && pageProgress < 100) {
            LinearProgressIndicator(
                progress = { webProgress },
                color = EncoreColors.Green,
                trackColor = Color.Transparent,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .animatedNavigationBarsPadding()
                    .height(2.dp),
            )
        }

        if (settingsShortcutAllowed) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_settings_24,
                contentDescription = stringResource(R.string.settings),
                onClick = { onOpenSettings?.invoke() },
                tint = EncoreColors.TextPrimary,
                modifier = Modifier
                    .animatedStatusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp)
                    .background(EncoreColors.CardElevated.copy(alpha = 0.92f), CircleShape),
            )
        }

        // The reload door's button: native chrome over the page's own top
        // right, the twin of the settings shortcut on the left. It never
        // reloads on the tap itself — the sheet below asks first.
        EncoreIconButton(
            iconRes = R.drawable.encore_icon_reload_24,
            contentDescription = stringResource(R.string.webview_reload),
            onClick = { reloadSheetOpen = true },
            tint = EncoreColors.TextPrimary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .animatedStatusBarsPadding()
                .padding(end = 12.dp, top = 8.dp)
                .background(EncoreColors.CardElevated.copy(alpha = 0.92f), CircleShape),
        )
        if (reloadSheetOpen) {
            WebViewReloadSheet(
                onConfirm = {
                    host.clearCacheAndReload()
                },
                onDismiss = { reloadSheetOpen = false }
            )
        }

        AnimatedVisibility(
            visible = splash,
            enter = fadeIn(
                tween(durationMillis = 340, easing = LinearOutSlowInEasing),
            ) + scaleIn(
                animationSpec = tween(durationMillis = 340, easing = LinearOutSlowInEasing),
                initialScale = 0.94f,
            ),
            exit = fadeOut(
                tween(durationMillis = 300, easing = FastOutLinearInEasing),
            ) + scaleOut(
                animationSpec = tween(durationMillis = 300, easing = FastOutLinearInEasing),
                targetScale = 1.06f,
            ),
        ) {
            SplashScreen()
        }

        val currentWebError = webError
        AnimatedVisibility(
            visible = currentWebError != null,
            enter = fadeIn(tween(durationMillis = 240, easing = LinearOutSlowInEasing)),
            exit = fadeOut(tween(durationMillis = 200, easing = FastOutLinearInEasing)),
        ) {
            if (currentWebError != null) {
                LoginWebErrorScreen(
                    error = currentWebError,
                    onRetry = retryWeb,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // The other way in: when this screen appears because the active
        // session lapsed, the accounts still saved on the device are offered
        // as one-tap chips above the navigation bar, so a second signed-in
        // account is reachable without typing anything. Hidden while the
        // splash resolves a webview login, which is about to leave anyway.
        if (savedAccounts.isNotEmpty() && onSwitchAccount != null && !splash) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(EncoreColors.Background.copy(alpha = 0.96f))
                    .animatedNavigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.switch_account),
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary
                    ),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    savedAccounts.forEach { account ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .encoreCardSurface(RoundedCornerShape(999.dp))
                                .clickable { onSwitchAccount(account) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EncoreProfileAvatar(
                                userDisplayName = account.name,
                                onClick = { onSwitchAccount(account) },
                                avatarUrl = account.imageUrl.takeIf { it.isNotBlank() },
                                size = 28.dp,
                                colorHex = account.colorHex
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = account.name.ifBlank {
                                    stringResource(R.string.listener)
                                },
                                style = EncoreTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Shown instead of the login webview when the system WebView provider
 * cannot be loaded at all (package missing, disabled or mid-update). */
@Composable
private fun WebViewUnavailableScreen(onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.system_webview_unavailable),
                style = EncoreTheme.typography.titleMedium,
                color = EncoreColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.webview_missing_message),
                style = EncoreTheme.typography.bodyMedium,
                color = EncoreColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(EncoreColors.Green)
                    .clickable { onRetry() }
                    .padding(horizontal = 28.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.retry),
                    style = EncoreTheme.typography.marginalBold.copy(
                        color = EncoreColors.PureBlack,
                        letterSpacing = 1.2.sp,
                    ),
                )
            }
        }
    }
}

/**
 * The Spotify-styled error page drawn over the webview when the login page
 * itself fails to load — no internet, an HTTP error or a broken certificate.
 * Network-shaped failures refresh by themselves the moment the connection
 * is back (see the auto-retry in [LoginScreen]); the button covers everything
 * else.
 */
@Composable
private fun LoginWebErrorScreen(
    error: LoginWebError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val network = error.causedByNetwork
    Box(
        modifier = modifier
            .background(EncoreColors.Background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(
                    if (network) R.drawable.encore_icon_cloud_off_24
                    else R.drawable.encore_icon_ban_24
                ),
                contentDescription = null,
                tint = EncoreColors.TextSecondary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(
                    if (network) R.string.youre_offline else R.string.something_went_wrong
                ),
                style = EncoreTheme.typography.titleLarge,
                color = EncoreColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    if (network) {
                        R.string.check_your_internet_connection_and_try_again
                    } else {
                        R.string.page_failed_to_load
                    }
                ),
                style = EncoreTheme.typography.bodyMedium,
                color = EncoreColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(EncoreColors.Green)
                    .clickable { onRetry() }
                    .padding(horizontal = 28.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.retry),
                    style = EncoreTheme.typography.marginalBold.copy(
                        color = EncoreColors.PureBlack,
                        letterSpacing = 1.2.sp,
                    ),
                )
            }
        }
    }
}

private suspend fun resolveAccount(
    host: LoginWebViewHost,
    spDc: String,
    log: (String) -> Unit,
): Resolve {
    if (!host.isOnPlayer) {
        log("not on the player yet (url=${host.webView.url})")
        return Resolve.NotReady
    }

    val session = host.readSession()
    val token = session?.token
    log(if (token != null) "session token ok (${token.length})" else "no session token")
    if (session != null) {
        EncoreAuth.saveToken(host.context, session.token, session.expiresAtMs)
        val account = EncoreAuth.fetchAccount(session.token)
        log(if (account != null) "/v1/me ok (${account.name})" else "/v1/me failed")
        if (account != null && account.name.isNotBlank()) return Resolve.Ok(account)
    }

    log("reading the user widget")
    val user = host.readUser()
    if (user != null) {
        if (user.isGuest) {
            log("user widget says guest")
            return Resolve.Guest
        }
        log("user widget ok (${user.name})")
        return Resolve.Ok(EncoreAuth.Account(name = user.name, imageUrl = user.avatarUrl))
    }
    log("user widget not found")

    log("token over http")
    val httpToken = EncoreAuth.fetchToken(host.context, spDc)
    log(if (httpToken != null) "http token ok (${httpToken.length})" else "http token: none")
    if (httpToken != null) {
        EncoreAuth.fetchAccount(httpToken)?.let { account ->
            if (account.name.isNotBlank()) return Resolve.Ok(account)
        }
        EncoreAuth.fetchProfile(host.context, httpToken)?.let { profile ->
            log("profileAttributes ok (${profile.name})")
            return Resolve.Ok(profile)
        }
    }
    return Resolve.NotReady
}
