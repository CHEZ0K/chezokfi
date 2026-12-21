package com.quackify.app

import android.widget.Toast

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.AppPrefs
import com.quackify.compose.screens.AppUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.MAIN)

enum class UpdateInstallPhase { Idle, Downloading, Installing }

internal class UpdateController {

    var appUpdate by mutableStateOf<AppUpdate?>(null)
        internal set

    var checking by mutableStateOf(false)
        internal set

    var checked by mutableStateOf(false)
        internal set

    var error by mutableStateOf<String?>(null)
        internal set

    var prompt by mutableStateOf<AppUpdate?>(null)
        internal set

    var phase by mutableStateOf(UpdateInstallPhase.Idle)
        internal set

    var downloadedMb by mutableStateOf(0f)
        internal set

    var totalMb by mutableStateOf(0f)
        internal set

    var speedMbps by mutableStateOf(0f)
        internal set

    internal var fetchTick by mutableStateOf(0)
        internal set

    internal var autoTick by mutableStateOf(0)

    internal var timerTick by mutableStateOf(0)

    private var manualPending = false

    private var lastCheckAt = 0L

    fun requestManualCheck() {
        manualPending = true
        fetchTick++
    }

    fun onHomeEntered() {
        autoTick++
    }

    fun snooze(context: android.content.Context) {
        AppPrefs.prefs(context, CLIENT_PREFS).edit()
            .putLong("updateSnoozeUntil", System.currentTimeMillis() + 6 * 60 * 60 * 1000L)
            .apply()
        prompt = null
    }

    suspend fun autoCheck(context: android.content.Context) {
        val manual = manualPending
        manualPending = false
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheckAt < 30 * 60_000L) return
        lastCheckAt = now
        checking = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runSuspendCatching { UpdateChecker.check(context) }
        }
        checking = false
        checked = true
        val found = result.getOrNull()
        appUpdate = found
        result.exceptionOrNull()?.let { failure ->
            error = failure.message ?: failure.javaClass.simpleName
            log.w("update check failed ${failure.message}")
        }
        if (found == null) {
            if (manual && error == null) {
                Toast.makeText(context, "No new updates yet", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!manual) {
            val snoozedUntil = AppPrefs.prefs(context, CLIENT_PREFS)
                .getLong("updateSnoozeUntil", 0L)
            if (snoozedUntil > now) {
                log.i("update found but snoozed for another ${(snoozedUntil - now) / 60000}min")
                return
            }
        }
        phase = UpdateInstallPhase.Idle
        prompt = found
    }

    suspend fun install(context: android.content.Context) {
        val target = prompt ?: appUpdate ?: return
        prompt = target

        if (!android.net.Uri.parse(target.url).path.orEmpty().endsWith(".apk", ignoreCase = true)) {
            prompt = null
            runSuspendCatching {
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target.url))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure {
                Toast.makeText(context, "Open the releases page to update", Toast.LENGTH_LONG).show()
            }
            return
        }

        try {
            // If the APK is already cached and valid, skip download entirely and prompt installation
            val cached = withContext(Dispatchers.IO) { UpdateInstaller.cachedApk(context, target) }
            val file = if (cached != null) {
                log.i("Using already downloaded update APK: ${cached.name}")
                cached
            } else {
                phase = UpdateInstallPhase.Downloading
                downloadedMb = 0f
                totalMb = 0f
                speedMbps = 0f
                val downloaded = withContext(Dispatchers.IO) {
                    UpdateInstaller.download(context, target) { done, total, speed ->
                        downloadedMb = done / 1_000_000f
                        totalMb = total / 1_000_000f
                        speedMbps = speed / 1_000_000f
                    }
                }
                if (downloaded == null) {
                    phase = UpdateInstallPhase.Idle
                    Toast.makeText(context, "Download failed or could not be verified", Toast.LENGTH_SHORT).show()
                    return
                }
                downloaded
            }

            phase = UpdateInstallPhase.Installing
            val failure = runSuspendCatching {
                UpdateInstaller.install(context, file) { ok, message ->
                    phase = UpdateInstallPhase.Idle
                    if (!ok) {
                        log.w("install failed $message")
                        // If the user was just redirected to Settings to enable unknown app installs,
                        // don't dismiss the prompt or show an error toast—let them return and install.
                        if (message != UpdateInstaller.ERR_PERMISSION_REQUIRED) {
                            prompt = null
                            Toast.makeText(context, "Install failed: $message", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }.exceptionOrNull()
            if (failure is kotlin.coroutines.cancellation.CancellationException) throw failure
            failure?.let {
                phase = UpdateInstallPhase.Idle
                Toast.makeText(context, "Install failed", Toast.LENGTH_SHORT).show()
            }
        } catch (cancellation: kotlin.coroutines.cancellation.CancellationException) {
            phase = UpdateInstallPhase.Idle
            throw cancellation
        }
    }

    companion object {
        /** The one controller the main window composes; the full-screen
         *  update page reads it so both surfaces watch the same install. */
        internal var shared: UpdateController? = null
            internal set

        /** True while the full-screen update page is on top: while it is,
         *  no in-app prompt may rise over it. */
        internal var pageInForeground by mutableStateOf(false)
    }
}

@Composable
internal fun rememberUpdateController(): UpdateController = remember {
    UpdateController().also { UpdateController.shared = it }
}

@Composable
internal fun UpdateEffects(controller: UpdateController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val targetVersion = controller.prompt?.version ?: controller.appUpdate?.version
        withContext(Dispatchers.IO) { UpdateInstaller.cleanup(context, keepVersion = targetVersion) }
        controller.onHomeEntered()
        while (isActive) {
            delay(30 * 60 * 1000L)
            controller.timerTick++
        }
    }
    LaunchedEffect(controller.autoTick, controller.timerTick, controller.fetchTick) {
        if (controller.autoTick == 0 && controller.timerTick == 0 && controller.fetchTick == 0) {
            return@LaunchedEffect
        }
        controller.autoCheck(context)
    }
    // The found release now opens as the full-screen update page instead
    // of the old popup dialog. The wait lets the app settle first, so the
    // page rises like the announcement it is rather than interrupting the
    // first frame of home.
    val lifecycleOwner = LocalLifecycleOwner.current
    var appResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            appResumed = event == Lifecycle.Event.ON_RESUME
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(controller.prompt, appResumed) {
        if (controller.prompt == null || !appResumed) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        // While the page is already showing, the update announcement
        // stays silent: no second surface may rise over the open page.
        // And a launch that missed its window (the app went to the
        // background mid-wait) is retried when the user returns.
        if (!appResumed || UpdateController.pageInForeground) return@LaunchedEffect
        runSuspendCatching { context.startActivity(UpdateActivity.launchIntent(context)) }
    }
}
