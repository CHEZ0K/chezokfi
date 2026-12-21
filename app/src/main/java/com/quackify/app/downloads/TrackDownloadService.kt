package com.quackify.app.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.quackify.compose.R
import com.quackify.compose.downloads.TrackDownloads
import com.quackify.backend.core.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The download flights' foreground home. The engine still runs the
 * flights; the service only stands in the foreground so the system
 * treats an in-flight download as work worth keeping the process for —
 * a download no longer dies with the app's last visible window.
 *
 * The service owns exactly one thing: the foreground notification, the
 * live progress of the active flight. The engine's settled notices ride
 * their own id, so the service's exit never wipes them.
 *
 * It lives in the app module — a Service is an app-level component, and
 * the manifest names it here — while the engine (TrackDownloads) stays
 * with the UI that renders its rows. The ui layer cannot reach this
 * class, so the engine holds a pluggable starter (set by MainActivity)
 * for the moment a flight needs holding.
 */
class TrackDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Only one collector ever stands: onStartCommand can arrive again. */
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The notification's own buttons land here: Cancel empties the whole
        // queue, Skip drops only the flight the gate is on. The rebuild below
        // then shows the queue as it stands — or the collector sends the
        // service home once no flight is left.
        when (intent?.action) {
            ACTION_CANCEL_ALL -> TrackDownloads.cancelAll()
            ACTION_SKIP -> TrackDownloads.skipCurrent()
        }
        val active = TrackDownloads.flights.value.entries.firstOrNull()
        val notification = progressNotification(
            title = active?.value?.title.orEmpty().ifBlank {
                getString(R.string.downloads_channel_name)
            },
            received = active?.value?.received ?: 0L,
            total = active?.value?.total ?: 0L,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                TrackDownloads.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(TrackDownloads.FOREGROUND_NOTIFICATION_ID, notification)
        }
        if (!observing) {
            observing = true
            observeFlights()
        }
        return START_NOT_STICKY
    }

    /**
     * The flights' mirror: the notification tracks the active flight,
     * and the service goes home the moment no flight is left in the
     * air — the foreground hold lasts exactly as long as the flights.
     */
    private fun observeFlights() {
        scope.launch {
            TrackDownloads.flights.collect { flights ->
                val active = flights.entries.firstOrNull()
                if (active == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val notification = progressNotification(
                    title = active.value.title,
                    received = active.value.received,
                    total = active.value.total,
                )
                runSuspendCatching {
                    NotificationManagerCompat.from(this@TrackDownloadService)
                        .notify(TrackDownloads.FOREGROUND_NOTIFICATION_ID, notification)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * The flight's notification face: the track's title over the flight's
     * own percent — "Downloading… 42%" — with the bar riding the same
     * fraction. A flight still resolving has no total, so the text stays
     * bare and the bar indeterminate.
     *
     * The body tap opens Local Files, Cancel drops the whole queue, and
     * Skip — only offered with another flight waiting behind the active
     * one — hands the gate to the next track instead.
     */
    private fun progressNotification(title: String, received: Long, total: Long): Notification {
        val fraction = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else 0f
        // The flights keep their queueing order, so the first entry is the
        // one the gate is on: Skip needs a later flight to hand the gate to,
        // and never makes sense on the queue's last item.
        val queue = TrackDownloads.flights.value.entries.toList()
        val text = when {
            total <= 0 -> getString(R.string.downloading)
            // A queue of many names the flight's place in line next to the
            // percent, so the notification answers "which one, how far" at
            // a glance: "Downloading… 42% [1/5]".
            queue.size > 1 -> getString(
                R.string.downloading_percent_position,
                (fraction * 100).toInt(),
                1,
                queue.size,
            )
            else -> getString(R.string.downloading_percent, (fraction * 100).toInt())
        }
        val activeKey = queue.firstOrNull()?.key
        val canSkip = queue.size > 1 && activeKey != null && activeKey != queue.last().key
        val builder = NotificationCompat.Builder(this, TrackDownloads.CHANNEL_ID)
            .setSmallIcon(R.drawable.encore_icon_download_24)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, (fraction * 100).toInt(), total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openLocalFilesPending())
            .addAction(
                R.drawable.encore_icon_x_24,
                getString(R.string.cancel),
                cancelAllPending(),
            )
        if (canSkip) {
            builder.addAction(
                R.drawable.encore_icon_skip_forward_24,
                getString(R.string.skip),
                skipPending(),
            )
        }
        return builder.build()
    }

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** The body tap: into the app and straight onto the Local Files page.
     * An implicit MAIN/LAUNCHER shape leaves the system to resolve the
     * app's launcher entry at fire time — and that entry is an
     * activity-alias, which at least one OEM stack declines to resolve,
     * so the tap died in "unable to resolve Intent" with nothing
     * happening on screen. The launch intent carries its resolved
     * component explicitly instead, which never needs resolving; the
     * implicit shape stays only as the last-resort fallback. */
    private fun openLocalFilesPending(): PendingIntent {
        val open = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(Intent.ACTION_MAIN)
                .setPackage(packageName)
                .addCategory(Intent.CATEGORY_LAUNCHER)
        open.putExtra(TrackDownloads.EXTRA_OPEN_LOCAL_FILES, true)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, 0, open, pendingFlags())
    }

    private fun cancelAllPending(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, TrackDownloadService::class.java)
            .setAction(ACTION_CANCEL_ALL),
        pendingFlags(),
    )

    private fun skipPending(): PendingIntent = PendingIntent.getService(
        this,
        2,
        Intent(this, TrackDownloadService::class.java)
            .setAction(ACTION_SKIP),
        pendingFlags(),
    )

    companion object {

        /** Notification action: drop every flight, active and queued. */
        const val ACTION_CANCEL_ALL =
            "com.quackify.app.downloads.TrackDownloadService.action.CANCEL_ALL"

        /** Notification action: drop the flight the gate is on. */
        const val ACTION_SKIP =
            "com.quackify.app.downloads.TrackDownloadService.action.SKIP"

        /** Starts the service, or re-holds it if it already stands. */
        fun start(context: Context) {
            runSuspendCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TrackDownloadService::class.java),
                )
            }
        }
    }
}
