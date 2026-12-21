package com.quackify.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.quackify.backend.api.Notifications
import com.quackify.backend.api.WhatsNew
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.AppPrefs
import com.quackify.backend.core.time.IsoTime
import com.quackify.compose.components.StartupNoticeDialog
import com.quackify.compose.components.StartupNoticeItem
import androidx.compose.animation.core.tween
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.MAIN)

/** What the popup previews, already capped to its row budget. */
internal data class StartupNotice(
    val releases: List<StartupNoticeItem>,
    val activityItems: List<StartupNoticeItem>,
)

/**
 * The startup notice: one look, per process, at both inboxes — the What's
 * New feed and the activity notifications — raised as this app's own popup
 * the moment the user lands in the library UI.
 *
 * A per-feed marker remembers the newest item the popup already told the
 * user about, so the same releases never re-announce on every launch; an
 * item with no readable timestamp is announced once and then relies on the
 * feed's own one-hour freshness window.
 */
internal class StartupNoticeController {

    var prompt by mutableStateOf<StartupNotice?>(null)
        private set

    private var checked = false

    suspend fun check(context: Context) {
        if (checked) return
        checked = true
        // The Settings > General switch owns whether this popup may exist at
        // all; off by default, so the quiet start is what a fresh install
        // gets.
        val prefs = AppPrefs.prefs(context, CLIENT_PREFS)
        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            log.i("startup notice: disabled in settings")
            return
        }
        val releases: List<com.quackify.backend.model.WhatsNewItem>
        val activity: List<com.quackify.backend.model.ActivityNotification>
        coroutineScope {
            val releaseFeed = async { runSuspendCatching { WhatsNew.feed(context) }.getOrNull() }
            val activityFeed = async { runSuspendCatching { Notifications.feed(context) }.getOrNull() }
            releases = releaseFeed.await()?.items.orEmpty()
            activity = activityFeed.await()?.items.orEmpty()
        }
        val lastReleaseAt = prefs.getLong(KEY_RELEASES_AT, 0L)
        val lastActivityAt = prefs.getLong(KEY_ACTIVITY_AT, 0L)
        // Items with no readable timestamp can't be ordered against the
        // marker, so they are announced once and then counted out by a
        // generation counter: the same feed can't re-raise them.
        val lastGeneration = prefs.getLong(KEY_GENERATION, 0L)

        // Untimed items (no readable timestamp) get exactly one generation:
        // the marker can't order them, so the generation counter stands in.
        val freshReleases = releases.filter {
            it.isNew && (whatsNewAt(it)?.let { at -> at > lastReleaseAt } ?: lastGeneration == 0L)
        }
        val freshActivity = activity.filter {
            it.isNew && (activityAt(it)?.let { at -> at > lastActivityAt } ?: lastGeneration == 0L)
        }
        log.i("startup notice: ${freshReleases.size} fresh release(s), " +
                "${freshActivity.size} fresh notification(s)"
        )
        if (freshReleases.isEmpty() && freshActivity.isEmpty()) return

        prompt = StartupNotice(
            releases = freshReleases.take(RELEASE_ROWS).map {
                StartupNoticeItem(title = it.title, subtitle = it.subtitle, imageUrl = it.imageUrl)
            },
            activityItems = freshActivity.take(ACTIVITY_ROWS).map {
                StartupNoticeItem(
                    title = it.title,
                    subtitle = it.actorNames.joinToString(", "),
                    imageUrl = it.entityImageUrl,
                )
            },
        )

        // Advance the markers as soon as the popup is raised: being told once
        // is enough, whether the user views the feed or waves it away.
        val nextReleaseAt = freshReleases.mapNotNull { whatsNewAt(it) }.maxOrNull() ?: lastReleaseAt
        val nextActivityAt = freshActivity.mapNotNull { activityAt(it) }.maxOrNull() ?: lastActivityAt
        prefs.edit()
            .putLong(KEY_RELEASES_AT, maxOf(lastReleaseAt, nextReleaseAt))
            .putLong(KEY_ACTIVITY_AT, maxOf(lastActivityAt, nextActivityAt))
            .putLong(KEY_GENERATION, lastGeneration + 1)
            .apply()
    }

    fun dismiss() {
        prompt = null
    }

    private fun isFresh(at: Long?, marker: Long): Boolean = at == null || at > marker

    private fun whatsNewAt(item: com.quackify.backend.model.WhatsNewItem): Long? =
        isoToMillis(item.timestamp)

    private fun activityAt(item: com.quackify.backend.model.ActivityNotification): Long? =
        item.atMillis.takeIf { it > 0L } ?: isoToMillis(item.createdTimestamp)

    private fun isoToMillis(iso: String): Long? =
        // IsoTime, not java.time.Instant: the app runs from API 24 and
        // java.time only exists from API 26. On Android 7 the old parse died
        // with a NoClassDefFoundError that this runCatching swallowed into a
        // null, so every item read as "untimed" — announced on the first
        // run, then counted out forever by the generation counter.
        IsoTime.toEpochMillis(iso)

    private companion object {
        const val KEY_ENABLED = "startupNoticeEnabled"
        const val KEY_RELEASES_AT = "startupNoticeReleasesAt"
        const val KEY_ACTIVITY_AT = "startupNoticeActivityAt"
        const val KEY_GENERATION = "startupNoticeGeneration"
        const val RELEASE_ROWS = 20
        const val ACTIVITY_ROWS = 20
    }
}

@Composable
internal fun rememberStartupNoticeController(): StartupNoticeController =
    remember { StartupNoticeController() }

/**
 * Runs the once-per-process check as soon as the logged-in UI composes and
 * shows the popup a beat later, so it never fights the splash or the update
 * prompt for the first frame.
 */
@Composable
internal fun StartupNoticeEffects(
    controller: StartupNoticeController,
    onOpenWhatsNew: () -> Unit,
    onOpenActivity: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        controller.check(context)
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(controller.prompt) {
        if (controller.prompt == null) {
            visible = false
            return@LaunchedEffect
        }
        delay(2500)
        visible = true
    }
    val notice = controller.prompt
    androidx.compose.animation.AnimatedVisibility(
        visible = visible && notice != null,
        enter = androidx.compose.animation.slideInVertically(
            initialOffsetY = { -it },
            animationSpec = tween(durationMillis = 320)
        ) + androidx.compose.animation.fadeIn(
            animationSpec = tween(durationMillis = 320)
        ),
        exit = androidx.compose.animation.slideOutVertically(
            targetOffsetY = { -it },
            animationSpec = tween(durationMillis = 240)
        ) + androidx.compose.animation.fadeOut(
            animationSpec = tween(durationMillis = 240)
        )
    ) {
        StartupNoticeDialog(
            releases = notice?.releases.orEmpty(),
            activityItems = notice?.activityItems.orEmpty(),
            onViewWhatsNew = {
                controller.dismiss()
                onOpenWhatsNew()
            },
            onViewActivity = {
                controller.dismiss()
                onOpenActivity()
            },
            onDismiss = { controller.dismiss() },
        )
    }
}
