package com.quackify.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import com.quackify.app.PlaybackHost
import com.quackify.backend.core.log.Logs
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object WidgetSync {

    private const val ACTIVE_INTERVAL_MS = 400L
    private const val IDLE_INTERVAL_MS = 3000L
    private const val NO_WIDGET_INTERVAL_MS = 30_000L
    private const val ERROR_BACKOFF_MS = 1000L
    private const val OPTIMISTIC_TTL_MS = 4000L

    private val log = Logs.of(Logs.Module.HOST)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Override(val snapshot: WidgetSnapshot, val at: Long)

    @Volatile
    private var loop: Job? = null

    @Volatile
    private var optimistic: Override? = null

    @Synchronized
    fun expectOptimistic(expected: WidgetSnapshot) {
        optimistic = Override(expected, SystemClock.elapsedRealtime())
    }

    @Synchronized
    fun resolve(live: WidgetSnapshot?, context: Context): WidgetSnapshot {
        reconcile(live)
        return optimistic?.snapshot ?: live ?: WidgetSnapshotStore.load(context)
    }

    @Synchronized
    private fun overrideActive(): Boolean = optimistic != null

    private fun reconcile(live: WidgetSnapshot?) {
        val current = optimistic ?: return
        if (SystemClock.elapsedRealtime() - current.at >= OPTIMISTIC_TTL_MS) {
            optimistic = null
            return
        }
        if (live != null && live.trackUri.isNotBlank() && current.snapshot.trackUri.isNotBlank() &&
            live.trackUri != current.snapshot.trackUri
        ) {
            optimistic = null
            return
        }
        if (live != null && live.isPlaying == current.snapshot.isPlaying &&
            live.isLiked == current.snapshot.isLiked
        ) {
            optimistic = null
        }
    }

    fun start(context: Context) {
        synchronized(this) {
            if (loop?.isActive == true) return
            val app = context.applicationContext
            loop = scope.launch {
                var lastKey: String? = null
                while (isActive) {
                    try {
                        // Most installs have no widget placed: skip the snapshot
                        // fingerprinting, the store write every 5 s of playback
                        // and the three provider refreshes entirely.
                        if (!anyWidgetPlaced(app)) {
                            lastKey = null
                            delay(IDLE_INTERVAL_MS)
                            continue
                        }
                        val bridge = PlaybackHost.bridge
                        val live = bridge
                            ?.let { WidgetSnapshot.from(it.state, it.progress, WidgetAlbumNames.nameFor(app, it)) }
                            ?.takeIf { it.hasTrack }
                        val snapshot = resolve(live, app)
                        val key = snapshot.fingerprint()
                        if (key != lastKey) {
                            lastKey = key
                            if (live != null && !overrideActive()) {
                                WidgetSnapshotStore.save(app, snapshot)
                            }
                            snapshot.coverUrl.takeIf { it.isNotBlank() }?.let { url ->
                                WidgetArt.prefetch(app, url) { pushNow(app) }
                            }
                            refresh(app)
                        }
                        delay(if (bridge == null) IDLE_INTERVAL_MS else ACTIVE_INTERVAL_MS)
                    } catch (canceled: CancellationException) {
                        throw canceled
                    } catch (t: Throwable) {
                        log.w("widget sync tick failed ${t.javaClass.simpleName}: ${t.message}", t)
                        lastKey = null
                        delay(ERROR_BACKOFF_MS)
                    }
                }
            }
        }
    }

    private const val PRESENCE_TTL_MS = 10_000L

    @Volatile
    private var presenceCheckedAt = 0L

    @Volatile
    private var widgetsPlaced = true

    /** Cached so the 400 ms loop does not hit AppWidgetManager on every tick. */
    private fun anyWidgetPlaced(context: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (presenceCheckedAt != 0L && now - presenceCheckedAt < PRESENCE_TTL_MS) return widgetsPlaced
        val manager = AppWidgetManager.getInstance(context) ?: return false
        widgetsPlaced = runCatching {
            listOf(HomeWidget::class.java, MusicCardWidget::class.java, SquareArtWidget::class.java).any {
                manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty()
            }
        }.getOrDefault(true)
        presenceCheckedAt = now
        return widgetsPlaced
    }

    /** A provider callback (widget added/updated) re-checks presence on the next tick. */
    fun invalidatePresence() {
        presenceCheckedAt = 0L
    }

    fun refreshSoon(context: Context) {
        val app = context.applicationContext
        scope.launch {
            refresh(app)
            delay(300L)
            refresh(app)
            delay(700L)
            refresh(app)
            delay(1500L)
            refresh(app)
        }
    }

    private fun pushNow(context: Context) {
        scope.launch { refresh(context) }
    }

    suspend fun refresh(context: Context) {
        try {
            HomeWidget.updateAllWidgets(context)
        } catch (t: Throwable) {
            log.w("HomeWidget update failed: ${t.message}", t)
        }
        try {
            MusicCardWidget.updateAllWidgets(context)
        } catch (t: Throwable) {
            log.w("MusicCardWidget update failed: ${t.message}", t)
        }
        try {
            SquareArtWidget.updateAllWidgets(context)
        } catch (t: Throwable) {
            log.w("SquareArtWidget update failed: ${t.message}", t)
        }
    }
}
