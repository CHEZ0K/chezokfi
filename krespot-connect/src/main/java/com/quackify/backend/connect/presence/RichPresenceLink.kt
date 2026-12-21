package com.quackify.backend.connect.presence

import android.content.Context
import android.os.Build
import com.quackify.backend.core.log.Logs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.PRESENCE)

/** What is playing, as the presence wants it: plain values, no player types. */
data class PresenceTrack(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val openUrl: String?,
    val positionMs: Long,
    val durationMs: Long,
    val rate: Float = 1f,
)

/** Where the publisher stands with the linked session. */
enum class PresencePhase {
    /** Nothing is linked; there is nothing to publish. */
    Idle,

    /** A session is linked but its gateway connection is not up yet. */
    Connecting,

    /** A live session could carry a card right now. */
    Live,
}

/**
 * The process-wide publisher for the "listening to" card.
 *
 * One socket per linked session, created lazily and torn down when the link
 * is removed. The app pushes playback state at it whenever something changes
 * (track, play/pause, seek); timestamps are absolute instants computed from
 * the position, so the countdown stays right for the whole track without a
 * push every second — and the rate is divided out first, because at 1.5x the
 * wall-clock time left is not the media time left.
 */
object RichPresenceLink {

    /**
     * The application the card presents itself as: the app's own, carrying
     * the app's own name and mark.
     */
    private const val APPLICATION_ID = "1576810979856228463"

    /** Where the app's card points readers who want the app itself. */
    private const val REPO_URL = "https://github.com/23fpsz/Quackify"

    /**
     * The app's own icon where the card's image service can fetch it: the
     * launcher icon itself, served raw from the app's public repo. The card
     * draws the application's icon wherever the payload supplies no image
     * of its own, and the portal's copy of that icon is a separate upload
     * that can drift from what the app actually ships — so the launcher
     * icon is registered instead and handed to both of those slots, and
     * the card wears what the app wears.
     */
    private const val APP_ICON_URL =
        "https://raw.githubusercontent.com/23fpsz/Quackify/main" +
            "/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"

    /** The card's call to action for the app, matching the app's own name. */
    private const val GET_BUTTON = "Get Quackify"

    /** The name on the card: this app, not the project it grew from. */
    private const val CARD_NAME = "Quackify"

    private var socket: GatewaySocket? = null
    private var linkedToken: String? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var currentTrack: (() -> PresenceTrack?)? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val swap = Mutex()

    private val phaseState = MutableStateFlow(PresencePhase.Idle)

    private const val CLEAR_TIMEOUT_MS = 1_500L

    /** Whether a session is linked and its socket is in a publishable state. */
    val connected: Boolean get() = socket != null

    /** The link's connection state, so a screen can say more than "linked". */
    val phase: StateFlow<PresencePhase> get() = phaseState

    /**
     * Points the publisher at a linked session token, or drops the link.
     *
     * A token change (first link, re-link, unlink) is the only thing that
     * rebuilds the socket; a mismatch means the old card belongs to an account
     * the user no longer wants published to.
     */
    fun retarget(context: Context, token: String?) {
        appContext = context.applicationContext
        scope.launch { swap.withLock { socketForLocked(token) } }
    }

    fun adoptCurrentTrack(source: () -> PresenceTrack?) {
        currentTrack = source
    }

    /**
     * The socket carrying [token], rebuilt when the target moved.
     *
     * Runs under the swap lock so a publish that lands a heartbeat after a
     * fresh link still finds its socket: the old flow read the field outside
     * the lock and could drop the first push of a session on the floor.
     */
    private fun socketForLocked(token: String?): GatewaySocket? {
        if (token == linkedToken) {
            socket?.let { return it }
            if (token == null) return null
        }
        socket?.shutdown()
        socket = null
        linkedToken = token
        if (token.isNullOrBlank()) {
            phaseState.value = PresencePhase.Idle
            return null
        }
        phaseState.value = PresencePhase.Connecting
        val fresh = GatewaySocket(
            token = token,
            device = Build.DEVICE,
            onSession = ::onSocketSession,
            onBlankSession = ::publishCurrentTrack,
        )
        socket = fresh
        fresh.start()
        log.i("publisher retargeted")
        return fresh
    }

    private fun onSocketSession(up: Boolean) {
        phaseState.value = when {
            up -> PresencePhase.Live
            phaseState.value == PresencePhase.Live -> PresencePhase.Connecting
            else -> phaseState.value
        }
    }

    private fun publishCurrentTrack() {
        val context = appContext ?: return
        val track = currentTrack?.invoke() ?: return
        publish(context, track)
    }

    /** Publishes a playing track as the live card. */
    fun publish(context: Context, track: PresenceTrack) {
        val linked = PresenceLinkStore.linked(context) ?: run {
            log.i("publish skipped: no linked session")
            return
        }
        log.i("publishing '${track.title}' by '${track.artist}' " +
                "pos=${track.positionMs}/${track.durationMs} rate=${track.rate}")
        scope.launch {
            val link = swap.withLock { socketForLocked(linked.token) } ?: return@launch
            val now = System.currentTimeMillis() / 1000L * 1000L
            val rate = track.rate.takeIf { it > 0f } ?: 1f
            // Whole seconds only: the card draws no finer grain, and rounding
            // keeps two pushes of the same track identical so the socket's
            // own dedupe absorbs a repeat instead of spending a frame on it.
            val consumedWallMs = (track.positionMs / rate).toLong() / 1000L * 1000L
            val leftWallMs = ((track.durationMs - track.positionMs).coerceAtLeast(0) / rate)
                .toLong() / 1000L * 1000L

            // The app's own icon takes the two slots the card would
            // otherwise fill with the application's icon: the corner circle
            // every card draws, and the large slot when a track has no
            // artwork to show. The URL is constant, so after the first
            // publish the registration cache answers without a round trip.
            val appIcon = PresenceApi.registerAsset(linked.token, APPLICATION_ID, APP_ICON_URL)
            if (appIcon == null) {
                log.w("app icon refused; the card falls back to the application's")
            }

            val artwork = track.artworkUrl
                ?.takeIf { it.startsWith("http") }
                ?.let {
                    val handle = PresenceApi.registerAsset(linked.token, APPLICATION_ID, it)
                    log.i("artwork ${if (handle != null) "registered" else "refused"} for $it")
                    handle
                }

            val title = if (rate != 1f) {
                "${track.title} [${"%.2fx".format(rate)}]"
            } else {
                track.title
            }

            // The card's button row, in the order a reader meets them: first
            // where the song lives, then where the app does. A missing open
            // url (a local file, say) leaves the app button standing alone.
            val buttons = buildList {
                track.openUrl?.let { add("Listen on Quackify" to it) }
                add(GET_BUTTON to REPO_URL)
            }

            link.publish(
                PresencePayload(
                    activities = listOf(
                        PresenceActivity(
                            name = CARD_NAME,
                            state = track.artist,
                            details = title,
                            type = PresenceActivity.TYPE_LISTENING,
                            startMs = now - consumedWallMs,
                            endMs = now + leftWallMs,
                            largeImage = artwork ?: appIcon,
                            smallImage = appIcon,
                            buttons = buttons.takeIf { it.isNotEmpty() },
                            applicationId = APPLICATION_ID,
                            displayType = PresenceActivity.DISPLAY_STATE,
                        ),
                    ),
                    status = linked.statusOverride.ifBlank { "online" },
                    sinceMs = now,
                ),
            )
        }
    }

    /**
     * Clears the card. Called on pause rather than on teardown so a paused
     * profile does not keep advertising a stopped track; the empty payload is
     * also what a reconnect replays, so a socket that dropped mid-pause cannot
     * come back showing stale playback.
     */
    fun quiet(context: Context) {
        val link = socket ?: return
        scope.launch { runSuspendCatching { link.clear() } }
    }

    /** Drops the socket and forgets the link; the settings unlink calls this. */
    fun unlink(context: Context) {
        PresenceLinkStore.clear(context)
        retarget(context, null)
    }

    /**
     * Re-sends whatever the card last said, without waiting for playback to
     * change. The reconnect row calls this once its redial lands, so a card
     * that went missing behind a wedged socket is back the moment the new
     * session is up.
     */
    fun nudgePublish() {
        val link = socket ?: return
        scope.launch { runSuspendCatching { link.republishLast() } }
    }

    /**
     * Redials the gateway for the linked session, if any.
     *
     * The settings pane offers this as a manual cure when the session looks
     * wedged; the socket keeps its resume bookkeeping across the hop, so the
     * card survives and replays on the new session.
     */
    fun reconnect() {
        scope.launch {
            val link = swap.withLock { socket } ?: return@launch
            log.i("manual reconnect requested")
            runSuspendCatching { link.forceReconnect() }
        }
    }

    fun shutdown() {
        socket?.shutdown()
        socket = null
        linkedToken = null
        scope.cancel()
    }

    /**
     * The last-ditch clear on the way out of the process: sends the empty
     * presence synchronously, then drops the socket.
     *
     * When the user swipes the app away mid-song, nothing else will ever
     * clear the card — the reconnect loop dies with the process, and the
     * service keeps rendering whatever the last frame said. This runs on the
     * caller's thread for that reason: a launch on a scope that dies with the
     * process may never get its turn.
     */
    fun shutdownAndClear() {
        val link = socket ?: return
        runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(CLEAR_TIMEOUT_MS) { link.clear() }
            }
        }
        link.shutdown()
        socket = null
        linkedToken = null
    }
}
