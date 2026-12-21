package com.quackify.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.quackify.app.bridge.QueueNavigatorState
import com.quackify.app.bridge.QueueTarget
import com.quackify.app.bridge.UriSources
import com.quackify.app.bridge.albumNameOf
import com.quackify.app.bridge.albumUriOf
import com.quackify.app.bridge.artistUriOf
import com.quackify.app.bridge.artistUrisOf
import com.quackify.app.bridge.asCommandTrack
import com.quackify.app.bridge.asTrackItem
import com.quackify.app.bridge.playingUri
import com.quackify.app.bridge.targetFrom
import com.quackify.backend.api.ArtistBanStore
import com.quackify.backend.api.Library
import com.quackify.backend.api.ListenReporter
import com.quackify.backend.api.Podcasts
import com.quackify.backend.api.Search
import com.quackify.backend.connect.KrespotConnect
import com.quackify.backend.connect.cluster.ClusterState
import com.quackify.backend.connect.cluster.ClusterTrack
import com.quackify.backend.connect.cluster.Device
import com.quackify.backend.connect.command.CommandTrack
import com.quackify.backend.connect.command.ContentType
import com.quackify.backend.connect.command.DirectFile
import com.quackify.backend.connect.command.PlaybackCommand
import com.quackify.backend.connect.command.RemoteCommand
import com.quackify.backend.connect.command.TrackUid
import com.quackify.backend.connect.state.DebugSource
import com.quackify.backend.connect.state.Snapshot
import com.quackify.backend.connect.zeroconf.LanDevice
import com.quackify.backend.connect.zeroconf.LanDiscovery
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.StreamSource
import com.quackify.backend.core.store.StreamSources
import com.quackify.backend.library.Krespot
import com.quackify.backend.library.SmartShuffleRow
import com.quackify.backend.library.SmartShuffleSource
import com.quackify.backend.library.TrackSource
import com.quackify.backend.model.ConnectDevice
import com.quackify.backend.model.DeviceKind
import com.quackify.backend.player.AudioPipelineSnapshot
import com.quackify.backend.player.AutomixBenchmarkResult
import com.quackify.backend.player.KrespotPlayer
import com.quackify.backend.player.LoudnessRefreshOutcome
import com.quackify.backend.player.PlayerEvent
import com.quackify.backend.player.PlayerState
import com.quackify.backend.player.VideoManifests
import com.quackify.compose.R
import com.quackify.compose.components.RepeatMode
import com.quackify.compose.components.ShuffleMode
import com.quackify.compose.downloads.TrackDownloads
import com.quackify.compose.downloads.TrackDownloads.LocalFileEntry
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.sheets.SleepTimerOption
import com.quackify.compose.shell.ChapterMarker
import com.quackify.compose.shell.ComposePlaybackState
import com.quackify.compose.shell.ComposePlayerListener
import com.quackify.compose.shell.PipelineInfo
import com.quackify.compose.shell.PlaybackProgress
import com.quackify.compose.shell.LoudnessTargetFeedback
import com.quackify.compose.shell.QueueEditKind
import com.quackify.compose.shell.QueueEditResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.time.Duration.Companion.milliseconds
import com.quackify.backend.core.util.runSuspendCatching

/** Mirrors the seek bar's coarse view of the engine: position and duration only. */
data class PlaybackProgressSnapshot(
    val positionMs: Long,
    val durationMs: Long,
)

private val log = Logs.of(Logs.Module.BRIDGE)

private const val SLEEP_FADE_MS = 15_000L

private const val SLEEP_FADE_TICK_MS = 250L

/** Shared local prefs file the client keeps its UI flags in. */
const val CLIENT_PREFS = "quackify.client"

/** Settings toggle: start playback as soon as the session's track loads. */
const val AUTOPLAY_ON_STARTUP_PREF = "autoplayOnStartup"
const val REALTIME_SYNC_PREF = "realtimeConnectSync"
const val LAST_TRACK_ARTIST_PREF = "lastTrackArtist"

/** Settings toggle: keep playing from a station when the context runs out. */
const val AUTOPLAY_ON_END_PREF = "autoplayOnEnd"

/** Settings toggle: prebuffer the next track so transitions carry no silence. */
const val GAPLESS_PREF = "gaplessPlayback"

/** Settings slider: how long the crossfade between two tracks runs, in ms. */
const val CROSSFADE_MS_PREF = "crossfadeMs"

/** Settings toggle: DJ-style transitions that beat-match the next track. */
const val AUTOMIX_PREF = "automix"

/** Settings toggle: pause when the BT, USB or wired audio output disconnects. */
const val PAUSE_ON_DISCONNECT_PREF = "pauseOnDisconnect"

/** Settings toggle: resume when a BT audio device connects. */
const val RESUME_ON_CONNECT_PREF = "resumeOnConnect"

/** Settings toggle: resume when wired headphones are plugged in. */
const val RESUME_ON_HEADPHONE_PREF = "resumeOnHeadphone"

/** The video/audio mode the user last picked, so the next video track follows it. */
const val VIDEO_MODE_PREF = "videoModePreferred"

/** Last context this phone played, so a cold start can rebuild its row list. */
const val CHAIN_CONTEXT_PREF = "chainContext"

/** The rows of that context, so the rebuild survives a cold start offline. */
const val CHAIN_ROWS_PREF = "chainRows"

private const val QUEUE_RETRY_MS = 1200L

private const val QUEUE_FLUSH_DEBOUNCE_MS = 1200L

private const val QUEUE_SETTLE_TRIES = 1

/** The clear re-reads the machine this many times before it reports the
 * queued rows as refused and rolls the sheet back. */
private const val CLEAR_SETTLE_TRIES = 1

private const val QUEUE_SETTLE_STEP_MS = 600L

/** How long an optimistic queue edit may stay on screen waiting for the
 * server's answer before the cluster's own order takes over again. */
private const val QUEUE_SETTLE_MAX_MS = 30_000L

private const val REASON_TRACKDONE = "trackdone"

class PlaybackBridge(private val context: Context) {

    private val connect = KrespotConnect(context)

    private val player = KrespotPlayer(context)

    // The remembered queue and last track belong to the active account, so a
    // bridge minted after a switch reads the new account's own session
    // instead of inheriting the previous account's.
    private val sessionAccount = EncoreAuth.activeAccountId(context)

    private val chainContextKey = scopedSessionKey(CHAIN_CONTEXT_PREF)

    private val chainRowsKey = scopedSessionKey(CHAIN_ROWS_PREF)

    private val lastArtistKey = scopedSessionKey(LAST_TRACK_ARTIST_PREF)

    private fun scopedSessionKey(base: String): String =
        if (sessionAccount.isBlank()) base else "$base.$sessionAccount"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Hands a remote device's volume (0..65535) to the connect cluster. */
    fun setRemoteVolume(deviceId: String, level: Int) {
        val clamped = level.coerceIn(0, 65535)
        scope.launch {
            val ok = runSuspendCatching { connect.setVolumeOn(deviceId, clamped) }.getOrDefault(false)
            if (!ok) log.w("remote volume: the command for '$deviceId' was refused")
        }
    }

    private var dealer: Job? = null

    private var deviceWatch: Job? = null

    private var remoteTick: Job? = null

    @Volatile
    var deviceSheetOpen: Boolean = false

    /** Devices the local network browse found, refreshed while the sheet is open. */
    @Volatile
    private var lanDevices: List<LanDevice> = emptyList()

    /** How long a LAN row stays listed after its last answer. */
    private val LAN_LEASE_MS = 60_000L

    /** Settings "Autoplay on startup": read from the local prefs at start(). */
    private var autoplayOnStartup: Boolean = false

    /** Settings "Gapless playback": read on demand, so the toggle applies live. */
    private fun gaplessEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(GAPLESS_PREF, false)

    private fun crossfadeMs(): Int =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getInt(CROSSFADE_MS_PREF, 0)

    private fun automixEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(AUTOMIX_PREF, false)

    private fun realtimeSyncEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(REALTIME_SYNC_PREF, false)

    /** Either way of queuing the next track ahead: plain prebuffer, crossfade or automix. */
    private fun seamlessEnabled(): Boolean = gaplessEnabled() || crossfadeMs() > 0 || automixEnabled()

    private fun pauseOnDisconnectEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(PAUSE_ON_DISCONNECT_PREF, true)

    private fun resumeOnConnectEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(RESUME_ON_CONNECT_PREF, false)

    private fun resumeOnHeadphoneEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(RESUME_ON_HEADPHONE_PREF, false)

    /** The track the engine is prebuffering to take over without a restart. */
    @Volatile
    private var gaplessQueuedUri: String = ""

    private var sleepTimerJob: Job? = null

    @Volatile
    private var sleepEndOfTrackArmed = false

    @Volatile
    private var sleepArmedTrackUri = ""

    private var adoptDuration: Long = 0L

    /**
     * The next track when the local queue decides it deterministically: repeat
     * one, the smart-shuffle picks, the user queue, the play order and the
     * context chain. Server-driven or randomised picks return null and the
     * normal advance handles them, because guessing wrong here would skip a
     * track the listener expected.
     */
    private fun peekNextTrack(ended: String): CommandTrack? {
        if (!seamlessEnabled()) return null
        if (ended.isBlank() || ended.startsWith(AD_PREFIX)) return null
        val server = connect.cluster.value
        val context = chainContext.ifBlank { server?.contextUri.orEmpty() }
        val rows = chainFor()
        if (repeatTrackOn(server)) return commandFor(ended, context)
        val upcoming = enhancedUpcoming(context, ended)
        if (upcoming.isNotEmpty()) {
            val pick = upcoming.map { it.uri }.firstOrNull { it != ended && !bannedCachedUri(it) }
            if (!pick.isNullOrBlank() && pick != ended) return commandFor(pick, context)
        }
        // The flat arrangement a queue edit left standing outranks the
        // tail, the play order snapshot and the context chain: the moved
        // row — context just as much as queued — plays where it was
        // dragged. The tail only ever holds the queued section of it,
        // which is exactly how a dragged context row used to slip back to
        // its original position.
        if (rearrangedUris.isNotEmpty()) {
            val dragged = rearrangedUris.firstOrNull { it != ended && !bannedCachedUri(it) }
            if (dragged != null) return commandFor(dragged, context)
        }
        queuedTail.firstOrNull { it.uri != ended && !bannedCachedUri(it.uri) }?.let { queued ->
            return CommandTrack(
                uri = queued.uri,
                name = queued.title,
                artists = queued.artist,
                album = "",
                albumUri = queued.albumUri,
                durationMs = queued.durationMs,
                imageUrl = queued.imageUrl.orEmpty(),
                explicit = queued.isExplicit,
                contentType = if (queued.uri.startsWith("spotify:episode:")) ContentType.EPISODE else ContentType.TRACK,
                files = emptyList(),
                dualFiles = emptyList(),
                directFiles = emptyList(),
                contextUri = context,
            )
        }
        if (sameList(sessionQueueContext, context) && sessionQueue.isNotEmpty()) {
            val rest = if (sessionQueue.firstOrNull() == ended) sessionQueue.drop(1) else sessionQueue
            rest.firstOrNull { it != ended && !bannedCachedUri(it) }?.let { return commandFor(it, context) }
        }
        if (shuffleOn(server) && !smartOn(server)) {
            // The shuffle order is as predictable as the linear one: the
            // permutation is kept for the list, and the advance walks the
            // same tail this computes. The old gate turned every seamless,
            // automix, crossfade and normalizer warm-up off under shuffle —
            // the transitions went cold exactly when the listener had asked
            // for them — so the pick is answered from the shuffle order
            // itself. Only Smart Shuffle stays unpredictable: its walk
            // spends rows as it goes, and guessing it wrong twice is worse
            // than not guessing.
            val tail = shuffleTail(context, rows, ended)
                .filter { it.isNotBlank() && it != ended && !bannedCachedUri(it) }
            val pick = tail.firstOrNull()
            if (pick != null) {
                return commandFor(pick, context)
            }
            log.i("seamless: the shuffle order has nothing after '${ended.takeLast(12)}', nothing pre-queued")
            return null
        }
        val at = rowOf(rows, ended)
        if (at >= 0) {
            var next = at + 1
            while (next in rows.indices && bannedCachedUri(rows[next])) next++
            if (next in rows.indices) return commandFor(rows[next], context)
            log.i("seamless: '${ended.takeLast(12)}' is the last playable row, nothing pre-queued")
        } else {
            log.i("seamless: '${ended.takeLast(12)}' is not in the context rows, nothing pre-queued")
        }
        return null
    }

    private fun commandFor(uri: String, context: String): CommandTrack {
        connect.cluster.value?.window()?.firstOrNull { it.uri == uri }?.let { return it.asCommandTrack() }
        decorated[uri]?.let { item ->
            return CommandTrack(
                uri = uri,
                name = item.title,
                artists = item.artist,
                album = "",
                albumUri = item.albumUri,
                durationMs = item.durationMs,
                imageUrl = item.imageUrl.orEmpty(),
                explicit = item.isExplicit,
                contentType = if (uri.startsWith("spotify:episode:")) ContentType.EPISODE else ContentType.TRACK,
                files = emptyList(),
                dualFiles = emptyList(),
                directFiles = emptyList(),
                contextUri = context,
            )
        }
        return CommandTrack(
            uri = uri,
            name = "",
            artists = "",
            album = "",
            albumUri = "",
            durationMs = 0L,
            imageUrl = "",
            explicit = false,
            contentType = if (uri.startsWith("spotify:episode:")) ContentType.EPISODE else ContentType.TRACK,
            files = emptyList(),
            dualFiles = emptyList(),
            directFiles = emptyList(),
            contextUri = context,
        )
    }

    /** Queues the next track into the live engine so the handoff is seamless. */
    private fun queueGaplessNext(currentUri: String) {
        if (!seamlessEnabled()) return
        if (sleepEndOfTrackArmed) {
            log.i("seamless: the sleep timer stops at this track, nothing pre-queued")
            return
        }
        // The video engine owns the stream while a video plays: there is no
        // audio playlist to queue into, and the marker this would set would
        // describe a queue that does not exist.
        if (videoActive()) return
        if (localQueueActive) {
            queueGaplessNextLocal(currentUri)
            return
        }
        val next = peekNextTrack(currentUri) ?: return
        if (!next.uri.startsWith("spotify:track:")) {
            log.i("seamless: '${next.uri.takeLast(12)}' is not a track, nothing pre-queued")
            return
        }
        if (!player.hasSourceFor(next.uri)) player.prefetch(next.uri, connect.spclientHost)
        player.queueNext(next, connect.spclientHost)
        gaplessQueuedUri = next.uri
        log.i("gapless: '${next.uri.takeLast(12)}' handed to the engine behind the current track")
    }

    /**
     * The repeat mode moved under the live track: the armed handover was
     * planned under the old mode, and at the track's end the pre-queued
     * item takes over without consulting advance()'s repeat check, so the
     * mode stayed a track behind until the next track change re-planned it.
     * Drop the armed item and plan it again under the new mode; one that
     * lands late or fails leaves nothing armed, and the normal advance
     * honors the mode instead.
     */
    private fun replanGaplessNext() {
        val current = state.trackUri
        if (current.isBlank()) return
        player.clearQueuedNext()
        gaplessQueuedUri = ""
        queueGaplessNext(current)
    }

    private var autoplayPending: Boolean = false
    private var autoplayArmedAt: Long = 0L

    /** Canvas loop enabled by the user; rides along every playback state report as is_video_on. */
    @Volatile
    var canvasOn: Boolean = false
        private set

    private var videoFlagsUri = ""

    /** The video/audio mode the user last picked; rides across tracks and restarts. */
    private var videoModePreferred = false

    /** The track whose video source is already being prefetched. */
    private var videoPrefetchUri = ""
    private val videoAutoSwitched = HashSet<String>()

    /** Account switches: music videos for tracks, other videos for episode video. */
    @Volatile
    var musicVideosAllowed: Boolean = true
        private set

    @Volatile
    var otherVideosAllowed: Boolean = true
        private set

    private var mirrors: Job? = null

    private var thresholdTrack = ""

    private class PlaySession(
        val uri: String,
        var machineTrack: CommandTrack?,
        var stateId: String,
        val startWallClock: Long,
        val startPositionMs: Long,
        var lastPositionMs: Long,
        val reasonStart: String,
        val internalPlayId: Int,
    ) {
        var playedMs = 0L
        var durationMs = 0L
    }

    private var playSession: PlaySession? = null

    private var playInternalPlayId = 0

    private var pendingReasonStart = "click"

    private var pendingReasonEnd = ""

    @Volatile
    private var screen: List<String> = emptyList()

    @Volatile
    private var chainRows: List<String> = emptyList()

    @Volatile
    private var chainContext: String = ""

    @Volatile
    private var localQueueActive = false

    @Volatile
    private var localQueueRows: List<LocalFileEntry> = emptyList()

    private var chainFullJob: Job? = null

    @Volatile
    private var chainFullContext: String = ""

    @Volatile
    private var rememberedChain: String = ""

    @Volatile
    private var rememberedRows: List<String> = emptyList()

    private var restoreJob: Job? = null

    private var primeJob: Job? = null

    @Volatile
    private var primedStationFor: String = ""

    private val restoreTried = HashSet<String>()

    @Volatile
    private var held: CommandTrack? = null
    private var blankSeen = ""

    private val hydrateTried = HashSet<String>()

    private val creditsTried = HashSet<String>()
    private var machineLearned = ""

    @Volatile
    private var pendingTrack = ""

    @Volatile
    private var pendingContext = ""

    @Volatile
    private var pendingIndex = -1

    @Volatile
    private var pendingAt = 0L

    @Volatile
    private var resumeUri = ""

    @Volatile
    private var resumeAt = 0L

    /** The track whose stream last failed, named so a play press replays
     *  that cut instead of knocking on an engine that no longer answers. */
    @Volatile
    private var streamFailedUri = ""

    @Volatile
    private var queuedTail: List<TrackItem> = emptyList()

    /** The queue order the user just set, mirrored on screen before the
     * server answers. publishQueue keeps showing these rows until the
     * cluster reports a new queue revision (or the write is refused). */
    private var pendingQueueOrder: List<String> = emptyList()
    private var pendingQueueRows: List<TrackItem> = emptyList()
    private var pendingContextRows: List<TrackItem> = emptyList()
    private var pendingQueueRevision: String = ""
    private var pendingQueueAt = 0L
    private var queueEditSerial = 0L
    private var queueFlushJob: Job? = null
    private var queueFlushRunning = false
    private val queueFlushAdds = LinkedHashSet<String>()
    private val queueFlushNexts = LinkedHashSet<String>()
    private val queueFlushHides = ArrayList<String>()
    private var queueFlushClear = false
    private var queueFlushArrange = false
    private var queueArrangementSameRows = false
    private var queueRollbackQueue: List<TrackItem> = emptyList()
    private var queueRollbackContext: List<TrackItem> = emptyList()
    private var queueRollbackTail: List<TrackItem> = emptyList()
    private var queueRollbackRearranged: List<String> = emptyList()
    private var queueRollbackOrder: List<String> = emptyList()
    private var queueRollbackChainRows: List<String> = emptyList()
    private var queueRollbackResumeRow = 0

    @Volatile
    private var pendingShuffle: Boolean? = null

    @Volatile
    private var shuffledContext: String = ""

    // The whole list being shuffled, loaded once per context and kept for
    // SHUFFLE_SOURCE_MS so a tap or a toggle does not download it again.
    private var shuffleSourceContext = ""
    private var shuffleSourceRows: List<String> = emptyList()
    private var shuffleSourceAt = 0L

    /**
     * The whole-list download in progress, shared by every caller for that
     * list. A tap, the cluster echo of that tap and a mode change each
     * started their own walk before, so one shuffled play of a long playlist
     * could run the same 100+ page download two or three times at once, and
     * every other request in the app queued behind them.
     */
    private var shuffleRowsLoad: kotlinx.coroutines.Deferred<List<String>?>? = null
    private var shuffleRowsLoadContext = ""

    /** The list and song a kept list was already fetched again for. */
    private var shuffleRefetchedFor = ""

    /**
     * Whether [shuffleOrder] covers the whole list (the order this phone
     * plays from). Otherwise it is the fallback permutation of the part of
     * the list on hand, and Spotify's server picks what follows a song.
     */
    private var shuffleOrderFull = false

    /**
     * A list that could not be loaded in full, and when. It is not fetched
     * again for [SHUFFLE_RETRY_MS], so a failure does not restart the whole
     * download (up to 200 pages) on every track change.
     */
    private var shuffleLoadFailedContext = ""
    private var shuffleLoadFailedAt = 0L

    /** The list the "couldn't load" notice was last shown for: once per list. */
    private var shuffleNoticeContext = ""

    /**
     * Bumped by every shuffle order request. Loading a big list takes a few
     * seconds, and a request that finishes after a newer one (two quick taps)
     * must not put back an order built around the earlier song.
     */
    private var shuffleRequestSerial = 0L

    @Volatile
    private var sessionQueue: List<String> = emptyList()

    @Volatile
    private var sessionQueueContext: String = ""

    /** Set the moment a context play restarts that context (the main play
     *  button, a row tap, an episode start): the machine's window still
     *  echoes the previous cursor's arrangement, so the first publish
     *  after the restart re-seeds "Next from" from the freshly captured
     *  chain instead of trusting the stale echo. */
    @Volatile
    private var contextRestartPending = false

    /**
     * The flat upcoming order the user's last queue edit left standing,
     * queue rows and context rows interleaved exactly as the sheet was
     * dragged. The seamless advance honours it before the queued tail and
     * the play order snapshot — a dragged row is what plays next, a
     * context row just as much as a queued one. Main-thread only.
     */
    @Volatile
    private var rearrangedUris: List<String> = emptyList()

    private val shuffleOrderLock = Any()

    @Volatile
    private var shuffleOrderContext: String = ""

    @Volatile
    private var shuffleOrderRows: List<String> = emptyList()

    @Volatile
    private var shuffleOrder: List<String> = emptyList()

    private val playedInShuffle = ArrayDeque<String>()

    @Volatile
    private var pendingRepeatContext: Boolean? = null

    @Volatile
    private var pendingRepeatTrack: Boolean? = null

    @Volatile
    private var pendingModeAt = 0L

    @Volatile
    private var pendingSmart: Boolean? = null

    @Volatile
    private var enhanceLens = ""

    @Volatile
    private var enhanceLensFor = ""

    @Volatile
    private var enhancedRows: List<SmartShuffleRow> = emptyList()
    private var playedSmart = mutableSetOf<String>()

    @Volatile
    private var enhancedFor = ""

    @Volatile
    private var enhanceInFlight = false

    private val decorated = java.util.concurrent.ConcurrentHashMap<String, TrackItem>()

    fun coverUrlFor(uri: String): String =
        state.coverUrl.takeIf { it.isNotBlank() && state.trackUri == uri }
            ?: (decorated[uri]?.imageUrl?.takeIf { it.isNotBlank() })
            ?: (queuedTail.firstOrNull { it.uri == uri }?.imageUrl?.takeIf { it.isNotBlank() })
            ?: ""

    private val undecoratable = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    private val playlistNames = java.util.concurrent.ConcurrentHashMap<String, String>()

    private val playlistNameTried = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    /**
     * Songs whose metadata request is still out. A new queue update asks only
     * for the songs not already in flight and leaves running requests alone:
     * it used to cancel the running one and start over, so with the queue
     * changing every few seconds the titles could take a long time to land.
     */
    private val decorateInFlight = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    /** Bumped when the metadata cache is dropped (account change, stop). */
    @Volatile
    private var decorateGeneration = 0L

    @Volatile
    private var resumeRow = -1

    @Volatile
    private var advancing = false

    @Volatile
    private var clusterSeen = ""

    @Volatile
    private var activeSeen = ""

    @Volatile
    private var engineSeen = ""

    val deviceId: String get() = connect.deviceId

    init {
        connect.accepts = accept@{ command ->
            if (command.isControl) return@accept true
            if (command.isReplaceState) return@accept true
            val track = command.currentTrack
            val named = track?.uri.orEmpty()
            val waiting = pendingActive()
            val sameContext = waiting &&
                pendingContext.isNotBlank() &&
                track?.contextUri == pendingContext
            val accepted = command.isAd ||
                    (waiting && (named == pendingTrack || sameContext)) ||
                    (!waiting && (!player.hasSource || player.state.value.trackUri == named))
            if (!accepted) {
                log.i("command dropped '${named.takeLast(12)}' " +
                        "pending='${pendingTrack.takeLast(12)}' waiting=$waiting " +
                        "ctx='${track?.contextUri?.takeLast(12).orEmpty()}' " +
                        "engine='${player.state.value.trackUri.takeLast(12)}'"
                )
            } else if (waiting && sameContext && named != pendingTrack) {
                log.i("command accepted: the server started '${track.name}' from the context we " +
                        "asked for instead of the row we named"
                )
            }
            accepted
        }
    }

    private var _state by mutableStateOf(ComposePlaybackState())
    var state: ComposePlaybackState
        get() = _state
        private set(value) {
            _state = value
            runSuspendCatching { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        }

    /** Bumped whenever the server confirms a queue edit the user made, so
     * the shell can toast the outcome. */
    var queueEditResult by mutableStateOf(QueueEditResult())
        private set

    /** Bumped whenever the licence endpoint answers 429, so the shell can
     * toast why playback is stalling while the gate retries on its own. */
    var licenceRateLimitedSignal by mutableStateOf(0)
        private set

    /** Bumped whenever a picked target loudness re-derives on the live
     * track, so the shell can toast whether the correction landed now or
     * waits for the measurement still running. */
    var loudnessTargetFeedback by mutableStateOf(LoudnessTargetFeedback())
        private set

    /** Bumped whenever the locked stream source fails on its own — a stream
     * error, a licence error, a track it cannot resolve — so the shell can
     * toast the failure with the way out: the stream sources settings,
     * where the lock that failed is one tap away from being lifted. */
    var lockedStreamFailedSignal by mutableStateOf(0)
        private set

    /** Bumped when a shuffle cannot download the context whole and keeps
     * Spotify's own order instead, so the shell can toast why the button
     * lit without the list moving. */
    var shuffleFallbackNoticeSignal by mutableStateOf(0)
        private set

    /** The armed benchmark's answer for this boot, shown as a sheet by the
     * shell and cleared once that sheet leaves. */
    var benchmarkResult by mutableStateOf<AutomixBenchmarkResult?>(null)
        private set

    fun consumeBenchmarkResult() {
        benchmarkResult = null
    }

    val progress = PlaybackProgress()

    val progressSnapshot: PlaybackProgressSnapshot
        get() = PlaybackProgressSnapshot(progress.positionMs, progress.durationMs)

    var cluster: ClusterState? by mutableStateOf(null)
        private set

    /** Album name the server's player state gives for [uri]; empty when it doesn't say. */
    fun albumTitleFor(uri: String): String {
        if (uri.isBlank()) return ""
        return connect.cluster.value?.window()?.firstOrNull { it.uri == uri }?.albumTitle.orEmpty()
    }

    /**
     * The volume normalizer's settings moved under the live track — the
     * switch flipped or the target picked: the engine re-derives the
     * armed cut's correction right away, so the change is heard on the
     * buffers that are already playing instead of on the next track.
     */
    fun refreshLoudness(reportOutcome: Boolean = false) {
        if (state.trackUri.isBlank()) return
        val outcome = runCatching { player.refreshNormalization() }
            .onFailure { log.w("loudness refresh failed: ${it.message}") }
            .getOrNull()
        if (reportOutcome && outcome != null) {
            loudnessTargetFeedback = LoudnessTargetFeedback(
                id = loudnessTargetFeedback.id + 1,
                pending = outcome == LoudnessRefreshOutcome.PENDING,
            )
        }
    }

    /**
     * The automix or crossfade setting moved under the live track: the
     * engine may already hold the next item armed with the old blend. The
     * armed handover is dropped and re-planned with the fresh settings, so
     * the change is heard on this track's ending instead of on the next
     * track. The window only stays open while the seekbar sits under 65%
     * of the duration — past that the blend may already be easing in, and
     * a swap there would cut it mid-word, so the change waits a track.
     */
    fun refreshTransition() {
        if (state.trackUri.isBlank()) return
        val duration = progress.durationMs
        if (duration > 0L && progress.positionMs * 100L >= duration * 65L) {
            log.i("transition refresh declined: '${state.trackUri.takeLast(12)}' is past 65% of ${duration}ms")
            return
        }
        log.i("transition refresh: re-planning the handover behind '${state.trackUri.takeLast(12)}'")
        player.clearQueuedNext()
        gaplessQueuedUri = ""
        queueGaplessNext(state.trackUri)
    }

    val listener = object : ComposePlayerListener {
        override fun onPlayPause() {
            scope.launch { toggle() }
        }

        override fun onSleepTimer(option: SleepTimerOption) {
            sleepTimer(option)
        }

        override fun onSkipNext() {
            if (state.repeatMode == RepeatMode.REPEAT_ONE) {
                log.i("skip next refused: repeat one keeps the track looping")
                return
            }
            scope.launch { skipTo(next = true) }
        }

        override fun onSkipPrevious() {
            scope.launch { skipTo(next = false) }
        }

        override fun onSkipToPreviousTrack() {
            scope.launch { skipTo(next = false, force = true) }
        }

        override fun onPreviousSwipe() {
            scope.launch { skipTo(next = false, force = true) }
        }

        override fun onSeek(positionMs: Long) {
            val cluster = connect.cluster.value
            val remoteActive = cluster?.activeDevice?.let { it.id != deviceId } == true
            if (remoteActive) {
                scope.launch { seekRemote(positionMs) }
                return
            }
            if (!player.hasSource) {
                log.w("seek $positionMs ignored, nothing loaded")
                return
            }
            val command = connect.playback
            if (command != null && (command.isAd || command.disallowSeeking)) {
                val why = if (command.isAd) "an ad is playing" else "the state disallows seeking"
                log.w("seek $positionMs ignored, $why")
                return
            }
            val duration = player.durationMs.takeIf { it > 0L } ?: progress.durationMs
            val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs
            log.i("seek $positionMs -> ${target}ms of ${duration}ms")
            progress.set(target, duration)
            player.seekTo(target)
            scope.launch { publishLocalFromEngine(target) }
        }

        override fun onShuffleToggle() {
            scope.launch { toggleShuffle() }
        }

        override fun onShuffleSmartToggle() {
            scope.launch { toggleShuffle(toSmart = true) }
        }

        override fun onRepeatToggle() {
            scope.launch { toggleRepeat() }
        }

        override fun onSwitchVideo(toVideo: Boolean) {
            videoModePreferred = toVideo
            com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS).edit()
                .putBoolean(VIDEO_MODE_PREF, toVideo)
                .apply()
            switchVideo(toVideo)
        }

        override fun onPlaybackSpeed(speed: Float) {
            val clamped = speed.coerceIn(0.5f, 3.5f)
            player.playbackRate(clamped)
            state = state.copy(playbackSpeed = clamped)
        }

        override fun onSkipSeek(deltaMs: Long) {
            val duration = player.durationMs.takeIf { it > 0L } ?: progress.durationMs
            val target = (progress.positionMs + deltaMs).coerceIn(0L, duration)
            onSeek(target)
        }

        override fun onPlayEpisode(uri: String, contextUri: String, hasVideo: Boolean) {
            if (hasVideo) {
                decorated[uri] = (decorated[uri] ?: TrackItem(title = "", artist = "", uri = uri))
                    .copy(hasVideo = true)
            }
            captureChain(contextUri)
            // An episode start restarts its show the same way a track play
            // restarts its context.
            contextRestartPending = true
            scope.launch { playTrack(uri, contextUri, -1) }
        }

        override fun onPlayEpisodeAtPosition(uri: String, contextUri: String, hasVideo: Boolean, positionMs: Long) {
            if (hasVideo) {
                decorated[uri] = (decorated[uri] ?: TrackItem(title = "", artist = "", uri = uri))
                    .copy(hasVideo = true)
            }
            captureChain(contextUri)
            // Same restart: the chapter tap replays the show from this row.
            contextRestartPending = true
            scope.launch {
                playTrack(uri, contextUri, -1)
                // A fresh episode start must land inside the chapter the user
                // tapped, not at 0:00. The engine needs a moment to actually
                // load the source, so the seek is retried briefly and stops
                // as soon as the position sticks (or the track moves on).
                val deadline = System.currentTimeMillis() + 10_000L
                while (System.currentTimeMillis() < deadline && !player.isPlaying) {
                    if (state.trackUri.isNotBlank() && state.trackUri != uri) return@launch
                    delay(100L)
                }
                val duration = player.durationMs.takeIf { it > 0L } ?: progress.durationMs
                val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs
                repeat(5) {
                    if (state.trackUri != uri) return@launch
                    player.seekTo(target)
                    delay(250L)
                    // The jump only counts once the engine actually sits at
                    // the chapter's start: the log reads "landed", so it
                    // belongs on the landing, not on the give-up.
                    if (player.positionMs >= target - 500L) {
                        log.i("episode chapter jump '$uri' landed at ${player.positionMs}ms " +
                                "of ${duration}ms after ${it + 1} attempt(s)")
                        return@launch
                    }
                }
                log.w("episode chapter jump '$uri' never reached ${target}ms of ${duration}ms")
            }
        }

        override fun onVideoQuality(height: Int) {
            player.selectVideoQuality(height)
        }

        override fun onVideoSurface(surface: android.view.Surface?) {
            player.videoSurface(surface)
        }

        override fun onPlayLocalQueue(entries: List<LocalFileEntry>, startIndex: Int): Boolean =
            playLocalQueue(entries, startIndex)

        override fun onPlayUri(uri: String) {
            if (localQueueActive) {
                val rows = localQueueRows
                val at = rows.indexOfFirst { it.uri == uri }
                if (at >= 0) playLocalQueue(rows, at)
                return
            }
            val enhanced = enhancedQueue(chainContext)
            val at = enhanced.indexOfFirst { it.uri == uri }
            if (at >= 0) {
                scope.launch { playTrack(uri, chainContext, at) }
                return
            }
            // A song tapped in the queue sheet: jump to it in the play order.
            // The songs before it are skipped, as on Spotify, instead of
            // playing next after it.
            val inOrder = sessionQueue.indexOf(uri)
            if (inOrder >= 0 && sessionQueueContext.isNotBlank() &&
                sessionQueueContext == chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() }
            ) {
                val orderContext = sessionQueueContext
                sessionQueue = sessionQueue.drop(inOrder + 1)
                log.i("play '${uri.takeLast(12)}' from the play order, ${sessionQueue.size} left after it")
                scope.launch { playTrack(uri, orderContext, chainRows.indexOf(uri)) }
                return
            }
            if (chainRows.any { it == uri }) {
                val index = chainRows.indexOf(uri)
                trimSessionQueueTo(uri)
                scope.launch { playTrack(uri, chainContext, index) }
                return
            }
            val context = screenContext(uri)
            captureChain(context)
            scope.launch {
                val first = connect.cluster.value
                    ?.takeIf { it.contextUri == uri }
                    ?.window()
                    ?.firstOrNull { it.isVisible }
                if (first != null) playTrack(first.uri, uri, 0) else playTrack(uri, context, -1)
            }
        }

        /**
         * A jump to a row the shuffle order still stands in front of: the
         * order keeps walking from the row the listener picked, not from
         * the one the stale head still names — otherwise the seamless
         * pre-queue replays a row the jump already passed.
         */
        private fun trimSessionQueueTo(uri: String) {
            if (sessionQueueContext != chainContext || sessionQueue.isEmpty()) return
            val at = sessionQueue.indexOf(uri)
            if (at >= 0) {
                sessionQueue = sessionQueue.drop(at + 1)
            } else {
                sessionQueue = emptyList()
            }
        }

        override fun onShufflePlay(contextUri: String, firstUri: String) {
            val rows = screen.takeIf { firstUri in it }.orEmpty()
                .filter { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") }
            val start = if (rows.isEmpty()) firstUri else rows.random()
            log.i("shuffle play '${contextUri.takeLast(16)}' starts at '${start.takeLast(12)}' of ${rows.size}")
            onPlayTrack(start, contextUri, screen.indexOf(start))
        }

        override fun onPlayTrack(uri: String, contextUri: String, index: Int) {
            captureChain(contextUri)
            sessionQueue = emptyList()
            sessionQueueContext = ""
            rearrangedUris = emptyList()
            // This play restarts the context: the machine's window still
            // describes the old cursor, so the next publish must rebuild the
            // queue from the freshly captured chain, not echo the stale one.
            contextRestartPending = true
            // A song picked by hand starts a new shuffle order from that song.
            // Reusing the stored order started it wherever the song happened
            // to sit in it, so only the songs after that spot followed.
            resetShuffleOrder()
            scope.launch {
                playTrack(uri, contextUri, index)
                if (shuffleOn(connect.cluster.value) && !smartOn(connect.cluster.value)) {
                    applyShuffleOrder(true, contextUri, uri)
                }
            }
        }

        override fun onListRendered(uris: List<String>) {
            if (uris == screen) return
            screen = uris
            log.d("screen list now ${uris.size} rows, head=${uris.firstOrNull()?.takeLast(12)}")
        }

        override fun onLoadPlaylist(uri: String) {
            if (uri.isBlank()) return
            log.i("load playlist '${uri.takeLast(12)}'")
            scope.launch { connect.refreshCluster() }
        }

        override fun onLoadAlbum(uri: String, albumName: String, artist: String) {
            if (uri.isBlank()) return
            log.i("load album '${uri.takeLast(12)}' by '$artist'")
            scope.launch { connect.refreshCluster() }
        }

        override fun onLoadArtist(uri: String, artistName: String) {
            if (uri.isBlank()) return
            log.i("load artist '${uri.takeLast(12)}'")
            scope.launch { connect.refreshCluster() }
        }

        override fun onDeviceSheetVisible(visible: Boolean) {
            deviceSheetOpen = visible
            if (visible) {
                scope.launch { connect.refreshCluster() }
            } else {
                LanDiscovery.stop()
            }
        }

        override fun onScanLocalNetworkDevices() {
            LanDiscovery.stop()
            LanDiscovery.start(context)
        }

        override fun onVolumeChange(deviceId: String, level: Float) {
            val clamped = level.coerceIn(0f, 1f)
            log.i("volume change: ${(clamped * 100).toInt()}% on '$deviceId'")
            scope.launch {
                val ok = connect.setVolumeOn(deviceId, (clamped * 65535).toInt())
                if (!ok) log.w("volume change: the command for '$deviceId' was refused")
            }
        }

        override fun onBroadcastNameChanged() {
            scope.launch {
                val cluster = connect.cluster.value
                if (cluster != null) publishDevices(cluster)
                if (player.hasSource && remoteTarget().isBlank()) {
                    publishLocalFromEngine()
                } else {
                    connect.republishDeviceIdentity()
                }
            }
        }

        override fun onSelectDevice(deviceId: String) {
            scope.launch {
                val target = connect.cluster.value?.devices?.firstOrNull { it.id == deviceId }
                    ?: if (deviceId == this@PlaybackBridge.deviceId) localDeviceRow(active = false) else null
                if (target == null) {
                    val lan = lanRow(deviceId)
                    if (lan != null) {
                        selectLanDevice(lan)
                    } else {
                        log.w("device select: '$deviceId' is not in the cluster any more")
                    }
                    return@launch
                }
                if (!target.canTransfer) {
                    log.w("device select: '" + target.name + "' cannot take the stream")
                    return@launch
                }
                val backHome = target.id == this@PlaybackBridge.deviceId
                log.i("device select '" + target.name + "' -> " +
                        if (backHome) "taking the stream back here" else "transfer"
                )
                if (backHome) {
                    state = state.copy(
                        controllingRemote = false,
                        activeDeviceName = "Quackify",
                        activeDeviceId = this@PlaybackBridge.deviceId,
                        connectedDevice = localOutputLabel(),
                        isBluetoothOutput = isLocalBluetooth(),
                        devices = state.devices.map { it.copy(active = it.id == this@PlaybackBridge.deviceId) }
                    )
                    takeBackHere()
                    return@launch
                }
                val wasPlaying = player.hasSource && player.isPlaying
                if (wasPlaying) {
                    log.i("device select: pausing this phone's audio for the handoff")
                    player.pause()
                }
                handoffAwayAt = SystemClock.elapsedRealtime()
                connect.holdsStream = false
                val ok = connect.transferTo(target.id)
                if (!ok) {
                    log.w("device select: the transfer to '" + target.name + "' was refused")
                    handoffAwayAt = 0L
                    connect.holdsStream = player.hasSource
                    if (wasPlaying) player.resume()
                    return@launch
                }
                state = state.copy(
                    controllingRemote = true,
                    activeDeviceName = target.name,
                    activeDeviceId = target.id,
                    connectedDevice = target.name,
                    isBluetoothOutput = false,
                    devices = state.devices.map { it.copy(active = it.id == target.id) }
                )
            }
        }

        override fun onLikeToggle() {
            val uri = state.trackUri
            if (!uri.startsWith("spotify:track:")) {
                log.w("like ignored, the state has no track uri")
                return
            }
            // The row this like belongs to, frozen: the write flies while
            // the playhead is free to move on, and a state read after it
            // lands describes whatever is playing by then.
            val title = state.title
            val artist = state.artist
            val next = !state.isLiked
            state = state.copy(isLiked = next)
            scope.launch {
                val ok = Library.setSaved(context, listOf(uri), next)
                log.i("like '${uri.takeLast(12)}' -> $next ok=$ok")
                if (!ok) {
                    // The rollback only lands on the row that failed: the
                    // next track carries its own heart, and flipping it
                    // unlikes a song nobody touched.
                    if (state.trackUri == uri) {
                        state = state.copy(isLiked = !next)
                    }
                } else {
                    val lastFmSettings =
                        com.quackify.app.lastfm.LastFmSettings.load(context)
                    val sessionKey =
                        com.quackify.app.lastfm.LastFmSecureStore.getSessionKey(context)

                    if (
                        lastFmSettings.syncLikesEnabled &&
                        !sessionKey.isNullOrBlank() &&
                        com.quackify.app.lastfm.LastFmRuntime.isConfigured(
                            lastFmSettings.apiKey,
                            lastFmSettings.sharedSecret
                        )
                    ) {
                        runSuspendCatching {
                            val api = com.quackify.app.lastfm.LastFmRuntime.client(
                                lastFmSettings.apiKey,
                                lastFmSettings.sharedSecret
                            )
                            com.quackify.app.lastfm.LastFmLikeSync(api).setLoved(
                                title = title,
                                artist = artist,
                                loved = next,
                                sessionKey = sessionKey
                            )
                        }.onFailure {
                            log.w("Last.fm like sync failed: ${it.message}")
                        }
                    }
                }
            }
        }

        override fun onLikeSet(liked: Boolean) {
            val uri = state.trackUri
            if (!uri.startsWith("spotify:track:")) {
                log.w("like set ignored, the state has no track uri")
                return
            }
            if (state.isLiked == liked) return
            // The library write already happened on the caller's side; this
            // only catches the playback state up so the hearts reflect it.
            log.i("like '${uri.takeLast(12)}' set -> $liked by the sheet pick")
            state = state.copy(isLiked = liked)
        }

        override fun onQueueAdd(uri: String) {
            queueAdd(uri)
        }

        override fun onQueueAddNext(uri: String) {
            queueAddNext(uri)
        }

        override fun onQueueHideRecommendation(uri: String) {
            queueHideEnhanced(uri)
        }

        override fun onQueueClear() {
            val cluster = connect.cluster.value ?: return
            if (queueEditBlocked()) return
            val previousQueue = state.queue
            val previousTail = queuedTail
            val previousRearranged = rearrangedUris
            // The transfer that opens the clear re-claims this stream and
            // republishes the local state while the set_queue is still in
            // flight; the tail must already be empty or that member PUT
            // re-seats the dropped rows on the server right after the
            // clear command removed them, and the read-back then paints
            // the queue right back into the sheet.
            queuedTail = emptyList()
            rearrangedUris = emptyList()
            state = state.copy(queue = emptyList())
            queueRollbackQueue = previousQueue
            queueRollbackTail = previousTail
            queueRollbackRearranged = previousRearranged
            queueFlushClear = true
            scheduleQueueFlush()
        }

        override fun onQueueSet(uris: List<String>) {
            if (localQueueActive) {
                applyLocalQueueArrangement(uris)
                return
            }
            val cluster = connect.cluster.value
            if (cluster == null) {
                log.w("queue set ignored, no cluster yet")
                return
            }
            if (uris.isEmpty()) return
            if (queueEditBlocked()) return
            val previousQueue = state.queue
            val previousContext = state.queueFromContext
            val previousTail = queuedTail
            val previousRearranged = rearrangedUris
            val previousOrder = sessionQueue
            val previousChainRows = chainRows
            val previousResumeRow = resumeRow
            val sameRows = uris.sorted() ==
                (previousQueue.map { it.uri } + previousContext.map { it.uri })
                    .filter { it.isNotBlank() }.sorted()
            val queuePool = previousQueue.toMutableList()
            val contextPool = previousContext.toMutableList()
            fun takeFrom(pool: MutableList<TrackItem>, uri: String): TrackItem? {
                val at = pool.indexOfFirst { it.uri == uri }
                return if (at >= 0) pool.removeAt(at) else null
            }
            val pendingRows = mutableListOf<TrackItem>()
            val pendingContext = mutableListOf<TrackItem>()
            uris.forEach { uri ->
                val fromQueue = takeFrom(queuePool, uri)
                if (fromQueue != null) {
                    pendingRows += fromQueue
                    return@forEach
                }
                val fromContext = takeFrom(contextPool, uri)
                if (fromContext != null) {
                    pendingContext += fromContext
                    return@forEach
                }
                val known = previousTail.firstOrNull { it.uri == uri }
                    ?: TrackItem(title = "", artist = "", uri = uri)
                pendingRows += known
            }
            val editId = ++queueEditSerial
            pendingQueueOrder = uris
            pendingQueueRows = pendingRows
            pendingContextRows = pendingContext
            pendingQueueRevision = cluster.queueRevision
            pendingQueueAt = SystemClock.elapsedRealtime()
            // The arrangement is the whole flat order — queue rows and
            // context rows together — because that is what the listener
            // dragged and what the set_queue write lands on the server.
            rearrangedUris = uris
            // The tail is the user queue only: parking the context rows here
            // made publishQueue append them after the queue section (a clone
            // on screen) and made the advance replay them as queued copies.
            queuedTail = pendingRows
            // With shuffle on, this phone's order decides what plays: the
            // songs moved or removed in the sheet have to change there too,
            // or a removed song still came up. The sheet shows only the head
            // of the order; everything past it keeps its place.
            if (shuffleOwnsOrder(cluster) || realtimeSyncEnabled()) {
                val shown = previousContext.mapTo(HashSet()) { it.uri }
                // Right after a skip the playing song still heads the order.
                val rest = sessionQueue.let { if (it.firstOrNull() == state.trackUri) it.drop(1) else it }
                sessionQueue = pendingContext.map { it.uri } + rest.filterNot { it in shown }
                if (cluster.contextUri.isNotBlank()) sessionQueueContext = cluster.contextUri
            }
            // The chain and the play order have to hear the edit too: a row
            // the sheet deleted still sat in both and still came up at the
            // next advance, and the persisted chain would have resurrected
            // it after a restart. Only what the sheet dropped goes — the
            // moves travel through the arrangement the sheet left standing.
            val dropped = (previousQueue.map { it.uri } + previousContext.map { it.uri })
                .filter { it.isNotBlank() && it !in uris }
            if (dropped.isNotEmpty()) {
                val droppedSet = dropped.toHashSet()
                if (sessionQueue.isNotEmpty()) {
                    sessionQueue = sessionQueue.filterNot { it in droppedSet }
                }
                if (chainRows.isNotEmpty()) {
                    val old = chainRows
                    val kept = old.filterNot { it in droppedSet }
                    if (kept.size != old.size) {
                        chainRows = kept
                        if (resumeRow in old.indices) {
                            resumeRow = old.take(resumeRow).count { it !in droppedSet }
                        }
                        rememberChain(chainContext)
                    }
                }
            }
            publishQueue(cluster)
            queueArrangementSameRows = sameRows
            queueRollbackQueue = previousQueue
            queueRollbackContext = previousContext
            queueRollbackTail = previousTail
            queueRollbackRearranged = previousRearranged
            queueRollbackOrder = previousOrder
            queueRollbackChainRows = previousChainRows
            queueRollbackResumeRow = previousResumeRow
            queueFlushArrange = true
            scheduleQueueFlush()
        }
    }

    private fun queueTailUris(uri: String): List<String> {
        val queued = state.queue.map { it.uri }.filter { it.isNotBlank() && it != uri }
        val context = state.queueFromContext.map { it.uri }.filter { it.isNotBlank() }
        return (queued + uri + context).distinct()
    }

    private fun queueNextUris(uri: String): List<String> {
        val queued = state.queue.map { it.uri }.filter { it.isNotBlank() && it != uri }
        val context = state.queueFromContext.map { it.uri }.filter { it.isNotBlank() }
        return (listOf(uri) + queued + context).distinct()
    }

    private fun queueEditBlocked(remote: Boolean = false): Boolean {
        if (remote || !queueFlushRunning) return false
        log.i("queue edit refused, the queue is still syncing with the server")
        reportQueueEdit(QueueEditKind.BUSY)
        return true
    }

    private fun scheduleQueueFlush() {
        queueFlushJob?.cancel()
        queueFlushJob = scope.launch {
            delay(QUEUE_FLUSH_DEBOUNCE_MS)
            runQueueFlush()
        }
    }

    private suspend fun runQueueFlush() {
        if (queueFlushRunning) return
        queueFlushRunning = true
        state = state.copy(queueBusy = true)
        try {
            val hides = queueFlushHides.toList()
            queueFlushHides.clear()
            hides.forEach { uri ->
                runSuspendCatching { runQueueHide(uri) }
                    .onFailure { log.w("queue hide flush failed ${it.javaClass.simpleName}") }
            }
            if (queueFlushClear) {
                queueFlushClear = false
                runQueueClear()
            }
            val nexts = queueFlushNexts.toList()
            queueFlushNexts.clear()
            nexts.forEach { uri ->
                runSuspendCatching { runQueueAddNext(uri) }
                    .onFailure { log.w("queue next flush failed ${it.javaClass.simpleName}") }
            }
            val adds = queueFlushAdds.toList()
            queueFlushAdds.clear()
            adds.forEach { uri ->
                runSuspendCatching { runQueueAdd(uri) }
                    .onFailure { log.w("queue add flush failed ${it.javaClass.simpleName}") }
            }
            if (queueFlushArrange) {
                queueFlushArrange = false
                runSuspendCatching { runQueueArrangement() }
                    .onFailure { log.w("queue arrangement flush failed ${it.javaClass.simpleName}") }
            }
        } finally {
            queueFlushRunning = false
            state = state.copy(queueBusy = false)
        }
    }

    private suspend fun runQueueClear() {
        val cluster = connect.cluster.value
        if (cluster == null) {
            queuedTail = queueRollbackTail
            rearrangedUris = queueRollbackRearranged
            state = state.copy(queue = queueRollbackQueue)
            reportQueueEdit(QueueEditKind.CLEAR_FAILED)
            return
        }
        val ok = runSuspendCatching { clearQueue(cluster) }.getOrDefault(false)
        if (ok) {
            reportQueueEdit(QueueEditKind.CLEAR)
            connect.refreshCluster(force = true)
        } else {
            queuedTail = queueRollbackTail
            rearrangedUris = queueRollbackRearranged
            state = state.copy(queue = queueRollbackQueue)
            reportQueueEdit(QueueEditKind.CLEAR_FAILED)
            log.w("queue clear refused, the server kept its rows")
        }
    }

    private suspend fun runQueueArrangement() {
        val uris = pendingQueueOrder
        if (uris.isEmpty()) return
        val cluster = connect.cluster.value ?: return
        val editId = queueEditSerial
        val allowed = uris.filter { uri ->
            val artist = artistUriOf(uri)
            artist.isBlank() || !ArtistBanStore.banned(context, artist)
        }
        if (allowed.size < uris.size) {
            log.i("queue set: dropped ${uris.size - allowed.size} banned row(s)")
        }
        if (allowed.isNotEmpty() &&
            writeQueue(
                allowed,
                cluster,
                cluster.prevTracks.reversed().takeLast(PREV_TRACKS_MAX),
            )
        ) {
            if (editId == queueEditSerial) {
                reportQueueEdit(if (queueArrangementSameRows) QueueEditKind.REORDER else QueueEditKind.REMOVE)
            }
            publishQueue(connect.cluster.value)
            if (realtimeSyncEnabled() && player.hasSource && remoteTarget().isBlank()) {
                publishLocalFromEngine()
            }
            settleQueueEdit()
            return
        }
        if (editId == queueEditSerial) {
            pendingQueueOrder = emptyList()
            pendingQueueRows = emptyList()
            pendingContextRows = emptyList()
            queuedTail = queueRollbackTail
            rearrangedUris = queueRollbackRearranged
            sessionQueue = queueRollbackOrder
            chainRows = queueRollbackChainRows
            resumeRow = queueRollbackResumeRow
            state = state.copy(queue = queueRollbackQueue, queueFromContext = queueRollbackContext)
            log.w("queue set rolled back, the server refused the new order")
            publishQueue(connect.cluster.value)
        }
    }

    private suspend fun writeQueue(
        uris: List<String>,
        cluster: ClusterState,
        prevRows: List<ClusterTrack> = emptyList(),
    ): Boolean {
        val knownQueued = cluster.queued.associateBy { it.uri }
        val knownContext = cluster.fromContext.associateBy { it.uri }
        val missing = uris.filter { uri ->
            knownQueued[uri] == null && knownContext[uri] == null &&
                (decorated[uri] ?: queuedTail.firstOrNull { it.uri == uri })?.title.isNullOrBlank()
        }
        if (missing.isNotEmpty()) {
            val rows = runSuspendCatching { TrackSource.decorate(context, missing) }.getOrDefault(emptyMap())
            rows.forEach { (uri, track) ->
                decorated[uri] = TrackItem(
                    title = track.title,
                    artist = track.artists,
                    uri = track.uri,
                    imageUrl = track.imageUrl.takeIf { it.isNotBlank() },
                    durationMs = track.durationMs,
                    isExplicit = track.explicit,
                    albumUri = track.albumUri,
                    albumName = track.album,
                    artistUri = track.artistUri,
                    artistUris = track.artistUris,
                    hasVideo = track.video,
                    isEnhanced = enhancedCached(uri),
                )
            }
            val currentDecorated = rows[state.trackUri]
            if (currentDecorated != null) {
                if (currentDecorated.explicit && !state.explicit) {
                    state = state.copy(explicit = true)
                }
                if (currentDecorated.imageUrl.isNotBlank() && state.coverUrl.isBlank()) {
                    state = state.copy(
                        coverUrl = currentDecorated.imageUrl,
                        title = state.title.ifBlank { currentDecorated.title },
                        artist = state.artist.ifBlank { currentDecorated.artists },
                        albumName = currentDecorated.album.ifBlank { state.albumName },
                    )
                }
            }
        }
        // A uri seated in both sections keeps both roles: the first pass in
        // the flattened order carries its queued copy, the second its context
        // copy, so the rewrite does not clone one role over the other.
        val seated = HashSet<String>()
        val tracks = uris.mapNotNull { uri ->
            val row = if (uri in seated) {
                knownContext[uri] ?: knownQueued[uri]
            } else {
                knownQueued[uri] ?: knownContext[uri]
            } ?: clusterRowFor(uri)
            seated += uri
            row
        }
        if (tracks.size != uris.size) {
            log.w("queue set: ${uris.size - tracks.size} of ${uris.size} rows have no metadata")
        }
        val ok = connect.setQueue(tracks, prevRows, queueCommandTarget())
        log.i("queue = ${tracks.size} rows ok=$ok")
        return ok
    }

    /**
     * Re-seats one freshly added queue row at the tail of the queued section.
     * The pending fields hold the tail order on screen until the server window
     * matches, and the set_queue write carries it back with the prev rows
     * echoed verbatim so the machine's history survives, the same rule
     * clearQueue follows.
     */
    private suspend fun moveQueuedRowToTail(
        uri: String,
        cluster: ClusterState,
        landedQueued: List<ClusterTrack>,
    ): Boolean {
        val reordered = landedQueued.filterNot { it.uri == uri } +
            landedQueued.last { it.uri == uri }
        val target = (reordered.map { it.uri } + cluster.fromContext.map { it.uri })
            .filter { it.isNotBlank() }
            .distinct()
        // A standing arrangement absorbs the re-seat: the tail write is
        // the new truth about the order, so the arrangement follows it.
        val standingRearranged = rearrangedUris
        if (standingRearranged.isNotEmpty()) rearrangedUris = target
        pendingQueueOrder = target
        pendingQueueRows = reordered.map { it.asTrackItem() }
        pendingContextRows = cluster.fromContext.map { it.asTrackItem() }
        pendingQueueRevision = cluster.queueRevision
        pendingQueueAt = SystemClock.elapsedRealtime()
        publishQueue(cluster)
        val prevRows = cluster.prevTracks.reversed().takeLast(PREV_TRACKS_MAX)
        val ok = writeQueue(target, cluster, prevRows)
        log.i("queue tail-seat '$uri' ok=$ok, ${target.size} row(s) in the window")
        if (ok) {
            connect.refreshCluster(force = true)
        } else {
            pendingQueueOrder = emptyList()
            pendingQueueRows = emptyList()
            pendingContextRows = emptyList()
            rearrangedUris = standingRearranged
        }
        return ok
    }

    private fun clusterRowFor(uri: String): ClusterTrack? {
        val row = decorated[uri] ?: queuedTail.firstOrNull { it.uri == uri } ?: return null
        return ClusterTrack(
            uri = uri,
            uid = "",
            title = row.title,
            artistName = row.artist,
            artistUri = row.artistUri,
            imageUrl = row.imageUrl.orEmpty(),
            albumTitle = "",
            albumUri = row.albumUri,
            durationMs = row.durationMs,
            explicit = row.isExplicit,
            creativeId = "",
            provider = "queue",
        )
    }

    /**
     * A system PLAY key with no track loaded — a dead session revived by the
     * Quick Panel, a headset's play button — resumes the server's last session
     * instead of restarting a fresh queue from its first track.
     */
    fun armMediaButtonResume() {
        autoplayOnStartup = true
        autoplayPending = true
        autoplayArmedAt = SystemClock.elapsedRealtime()
        val seeded = connect.cluster.value
        if (seeded != null && seeded.track.uri.isNotBlank()) {
            mirror(seeded)
        } else {
            scope.launch { runSuspendCatching { connect.refreshCluster() } }
        }
    }

    /** Re-asks the library whether the track on screen is still the liked one. */
    fun recheckLiked() {
        val uri = state.trackUri
        if (!uri.startsWith("spotify:track:")) return
        scope.launch {
            val saved = Library.saved(context, listOf(uri))
            if (state.trackUri == uri) {
                state = state.copy(isLiked = uri in saved)
            }
        }
    }

    fun start() {
        if (dealer != null) return
        adoptLegacySessionPrefs()
        log.i("start device=$deviceId (queue echo fix)")
        (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            ?.registerAudioDeviceCallback(localOutputWatcher, Handler(Looper.getMainLooper()))
        context.applicationContext.registerReceiver(
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
        )
        autoplayOnStartup = com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(AUTOPLAY_ON_STARTUP_PREF, false)
        videoModePreferred = com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(VIDEO_MODE_PREF, false)
        autoplayPending = true
        autoplayArmedAt = SystemClock.elapsedRealtime()
        if (autoplayOnStartup) log.i("autoplay on startup is armed")
        player.onFocusPause = { scope.launch { reportPaused() } }
        player.onFocusResume = { scope.launch { reportResumed() } }
        player.onFocusDuck = { ducked ->
            if (ducked) log.i("another app is talking over us, the volume is down") else
                log.i("the other app is done, the volume is back")
        }
        player.onLicenceRateLimited = {
            // With a lock standing, the same refusal is the locked source
            // dying on its own: it reads as a stream error with a way out,
            // not as the quiet stall an unlocked last-source refusal is.
            scope.launch {
                if (StreamSources.locked(context) != null) lockedStreamFailedSignal++
                else licenceRateLimitedSignal++
            }
        }
        player.onBenchmarkResult = { result ->
            scope.launch { benchmarkResult = result }
        }
        player.warm()
        if (autoplayOnStartup) {
            scope.launch {
                // The ban set needs a round trip of its own, so the source warm
                // runs beside it instead of behind it; a banned artist just
                // leaves the warmed source unused, toggle still refuses it.
                val banWarm = async { ArtistBanStore.warm(context) }
                player.resumeLast(connect.spclientHost)
                banWarm.await()
                val savedArtist = com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
                    .getString(lastArtistKey, "").orEmpty()
                if (savedArtist.isNotBlank() && ArtistBanStore.bannedCached(savedArtist)) {
                    log.i("resume: the saved track's artist '$savedArtist' is banned, the warm source stays unused")
                }
            }
        }
        connect.holdsStream = false
        deviceWatch = scope.launch {
            while (true) {
                delay((if (deviceSheetOpen || state.controllingRemote) DEVICE_WATCH_MS else DEVICE_POLL_MS).milliseconds)
                when {
                    player.hasSource -> {
                        val cluster = connect.cluster.value
                        val other = cluster?.activeDeviceId
                            ?.takeIf { it.isNotBlank() && it != deviceId }
                        if (other != null && handoffAwayAt > 0L) handoffAwayAt = 0L
                        val remoteLive = other != null && cluster != null &&
                                cluster.isPlaying &&
                                System.currentTimeMillis() - cluster.stateAtMs < TRANSFER_FRESH_MS
                        if (other != null && (!player.isPlaying || remoteLive)) {
                            connect.holdsStream = false
                            connect.refreshCluster()
                        } else if (handoffAwayInFlight()) {
                            log.i("a handoff is walking to another device, not claiming the slot back")
                            connect.holdsStream = false
                            connect.refreshCluster()
                        } else {
                            if (other != null && !connect.holdsStream) {
                                log.i("the engine plays while the slot still names " +
                                        "'${other.take(8)}', claiming it by publishing")
                            }
                            connect.holdsStream = true
                            publishLocalFromEngine()
                        }
                    }
                    else -> {
                        connect.holdsStream = false
                        connect.refreshCluster()
                    }
                }
            }
        }
        remoteTick = scope.launch {
            while (true) {
                delay(REMOTE_TICK_MS.milliseconds)
                advanceRemote()
            }
        }
        dealer = scope.launch {
            runSuspendCatching { connect.frames().collect { } }
                .onFailure { log.i("dealer stopped ${it.javaClass.simpleName}: ${it.message}") }
        }
        mirrors = scope.launch {
            launch { connect.cluster.collect(::mirror) }
            launch {
                // LAN rows live beside the cluster rows: a speaker the network
                // browse found never leaves this list until it stops answering.
                LanDiscovery.devices.collect { found ->
                    lanDevices = found.values.filter {
                        android.os.SystemClock.elapsedRealtime() - it.seenAtMs < LAN_LEASE_MS
                    }
                    this@PlaybackBridge.cluster?.let { publishDevices(it) }
                }
            }
            launch { connect.command.collect(::mirrorState) }
            launch { connect.pushes.collect(::smokeReport) }
            launch {
                connect.transfers.collect {
                    log.i("a transfer landed here, taking the stream back")
                    connect.refreshCluster()
                    takeBackHere()
                }
            }
            launch { connect.remoteCommands.collect(::onRemoteCommand) }
            launch { connect.registered.collect { log.i("registered=$it") } }
            launch {
                connect.connectionId.collect {
                    if (it.isNotBlank()) log.i("connection=${it.take(24)}")
                }
            }
            launch { player.events.collect(::onPlayerEvent) }
            launch {
                snapshotFlow { state.trackUri }
                    .filter { it.startsWith("spotify:track:") }
                    .collect { recheckLiked() }
            }
            launch {
                snapshotFlow { state.trackUri }.collect { uri ->
                    if (!sleepEndOfTrackArmed) return@collect
                    if (uri.isBlank()) {
                        sleepEndOfTrackArmed = false
                        state = state.copy(sleepTimer = null, sleepTimerEndsAtMs = 0L)
                        return@collect
                    }
                    if (uri == sleepArmedTrackUri) return@collect
                    sleepEndOfTrackArmed = false
                    log.i("sleep timer: the armed track gave way to '${uri.takeLast(12)}', stopping")
                    fireSleepTimer()
                    state = state.copy(sleepTimer = null, sleepTimerEndsAtMs = 0L)
                }
            }
            launch {
                player.state.collect { playing ->
                    if (state.controllingRemote) return@collect
                    trackPlaySession(playing)
                    val waiting = held
                    val engineUri = playing.trackUri
                    val engineOwns = player.hasSource && engineUri.isNotBlank()
                    // A held track only repaints the screen once the engine
                    // truly plays it: play() stamps the uri optimistically
                    // while the source is still resolving, and adopting the
                    // held identity in that window shows the next track's
                    // artwork over the audio that is still the previous one.
                    val engineStarted = playing.playing || playing.fileId.isNotBlank()
                    val local = engineOwns && engineStarted &&
                        (waiting == null || engineUri == waiting.uri)
                    val position = if (engineOwns) playing.positionMs else progress.positionMs
                    val duration = if (engineOwns) {
                        playing.durationMs.takeIf { it > 0L } ?: progress.durationMs
                    } else {
                        progress.durationMs
                    }
                    val nextUris = if (engineOwns && engineUri != state.trackUri) artistUrisOf(engineUri)
                    else state.artistUris
                    val sameTrack = !engineOwns || engineUri == state.trackUri
                    val candidate = if (!sameTrack) {
                        decorated[engineUri] ?: queuedTail.firstOrNull { it.uri == engineUri }
                    } else null
                    if (!sameTrack && (candidate == null || candidate.imageUrl.isNullOrBlank())) {
                        scheduleDecorate(listOf(engineUri))
                    }
                    val next = state.copy(
                        title = when {
                            local && waiting != null && waiting.name.isNotBlank() -> waiting.name
                            !sameTrack -> candidate?.title.orEmpty()
                            else -> state.title
                        },
                        artist = when {
                            local && waiting != null && waiting.artists.isNotBlank() -> waiting.artists
                            !sameTrack -> candidate?.artist.orEmpty()
                            else -> state.artist
                        },
                        coverUrl = when {
                            local && waiting != null && waiting.imageUrl.isNotBlank() -> waiting.imageUrl
                            !sameTrack -> candidate?.imageUrl.orEmpty()
                            else -> state.coverUrl
                        },
                        trackUri = if (engineOwns) engineUri else state.trackUri,
                        streamSource = if (engineOwns) playing.source.key else state.streamSource,
                        videoId = if (engineOwns) playing.videoId else state.videoId,
                        artistUri = if (engineOwns && engineUri != state.trackUri) {
                            candidate?.artistUri?.takeIf { it.isNotBlank() } ?: artistUriOf(engineUri)
                        } else state.artistUri,
                        artistUris = nextUris,
                        artistNames = state.artistNames.takeIf { nextUris == state.artistUris }.orEmpty(),
                        albumUri = if (engineOwns && engineUri != state.trackUri) {
                            candidate?.albumUri?.takeIf { it.isNotBlank() } ?: albumUriOf(engineUri)
                        } else state.albumUri,
                        albumName = when {
                            local && waiting != null && waiting.album.isNotBlank() -> waiting.album
                            engineOwns && engineUri != state.trackUri -> {
                                candidate?.albumName?.takeIf { it.isNotBlank() } ?: albumNameOf(engineUri)
                            }
                            else -> state.albumName
                        },
                        explicit = if (sameTrack) state.explicit else candidate?.isExplicit ?: false,
                        isPlaying = if (engineOwns) playing.playing else state.isPlaying,
                        isBuffering = if (engineOwns) playing.buffering else false,
                    )
                    val identityChanged = next.trackUri != state.trackUri ||
                        next.streamSource != state.streamSource ||
                        next.videoId != state.videoId ||
                        next.title != state.title || next.artist != state.artist ||
                        next.coverUrl != state.coverUrl || next.artistUri != state.artistUri ||
                        next.albumUri != state.albumUri || next.isPlaying != state.isPlaying ||
                        next.isBuffering != state.isBuffering
                    progress.set(position, duration)
                    if (!identityChanged && state == next) {
                        threshold(playing)
                        return@collect
                    }
                    // The pipeline read rides the identity flip: the decoder
                    // settles at the same moment the playing state does, so
                    // the sheet never shows figures a track change overtook.
                    val settled = if (identityChanged) pipelineInfoOf(player.audioPipeline()) else state.pipeline
                    state = if (settled == state.pipeline) next else next.copy(pipeline = settled)
                    if (identityChanged) hydrateArtistCredits()
                    if (next.trackUri.startsWith("spotify:track:") && next.artistUri.isNotBlank()) {
                        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS).edit()
                            .putString(lastArtistKey, next.artistUri)
                            .apply()
                    }
                    if (local && waiting != null) {
                        held = null
                        log.i("held '${waiting.name}' took the engine")
                    }
                    if (engineUri.isNotBlank() && engineUri != engineSeen) {
                        engineSeen = engineUri
                        publishQueue(connect.cluster.value)
                    }
                    threshold(playing)
                }
            }
        }
    }

    fun handOff() {
        pauseRemoteOnExit()
    }

    fun stop() {
        pauseRemoteOnExit()
        val session = playSession
        playSession = null
        scope.launch(NonCancellable + Dispatchers.Main.immediate) {
            runSuspendCatching {
                withTimeoutOrNull(2_000L.milliseconds) { session?.let { finishPlaySession(it, "logout") } }
            }.onFailure { log.w("stream report on stop failed ${it.javaClass.simpleName}") }
            runSuspendCatching {
                withTimeoutOrNull(2_000L.milliseconds) { connect.unregister() }
            }.onFailure { log.w("unregister on stop failed ${it.javaClass.simpleName}") }
            // A lifecycle stop keeps the Connect identity: the same member id
            // re-registers on the next start, so a stop that landed inside an
            // offline window — its DELETE refused, the server still holding this
            // phone as the active member — comes home instead of leaving a
            // phantom "Quackify" that the controls get posted to.
            connect.reset(keepDeviceId = true)
        }
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrackArmed = false
        sleepArmedTrackUri = ""
        connect.holdsStream = false
        runSuspendCatching { context.applicationContext.unregisterReceiver(noisyReceiver) }
            .onFailure { log.w("noisy receiver unregister failed ${it.javaClass.simpleName}") }
        runSuspendCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.unregisterAudioDeviceCallback(localOutputWatcher)
        }
        dealer?.cancel()
        dealer = null
        deviceWatch?.cancel()
        deviceWatch = null
        remoteTick?.cancel()
        remoteTick = null
        mirrors?.cancel()
        mirrors = null
        player.release()
        thresholdTrack = ""
        held = null
        clearPending()
        chainRows = emptyList()
        chainContext = ""
        rememberedChain = ""
        rememberedRows = emptyList()
        restoreJob?.cancel()
        restoreJob = null
        restoreTried.clear()
        queuedTail = emptyList()
        rearrangedUris = emptyList()
        decorated.clear()
        decorateGeneration++
        decorateInFlight.clear()
        undecoratable.clear()
        resumeRow = -1
        advancing = false
        clusterSeen = ""
        activeSeen = ""
        engineSeen = ""
        cluster = null
        state = ComposePlaybackState()
        progress.reset()
        scope.cancel()
        hydrateTried.clear()
        creditsTried.clear()
        machineLearned = ""
        log.i("bridge stopped, every collector and the socket are gone")
    }

    fun reset() {
        log.i("reset, dropping the device state of the previous session")
        runSuspendCatching { context.applicationContext.unregisterReceiver(noisyReceiver) }
            .onFailure { log.w("noisy receiver unregister failed ${it.javaClass.simpleName}") }
        runSuspendCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.unregisterAudioDeviceCallback(localOutputWatcher)
        }
        dealer?.cancel()
        dealer = null
        deviceWatch?.cancel()
        deviceWatch = null
        remoteTick?.cancel()
        remoteTick = null
        mirrors?.cancel()
        mirrors = null
        queueFlushJob?.cancel()
        queueFlushJob = null
        queueFlushRunning = false
        queueFlushAdds.clear()
        queueFlushNexts.clear()
        queueFlushHides.clear()
        queueFlushClear = false
        queueFlushArrange = false
        if (player.isPlaying) player.pause()
        val publishFinalState = connect.holdsStream && player.hasSource && !localQueueActive
        scope.launch(NonCancellable + Dispatchers.Main.immediate) {
            runSuspendCatching {
                withTimeoutOrNull(2_000L.milliseconds) {
                    if (publishFinalState) publishLocalFromEngine(playing = false)
                }
            }.onFailure { log.w("reset cleanup failed ${it.javaClass.simpleName}") }
            runSuspendCatching {
                withTimeoutOrNull(2_000L.milliseconds) { connect.unregister() }
            }.onFailure { log.w("reset cleanup failed ${it.javaClass.simpleName}") }
            connect.reset()
        }
        Device.forget(context)
        scope.cancel()
        player.reset()
        thresholdTrack = ""
        playSession = null
        pendingReasonStart = "click"
        pendingReasonEnd = ""
        held = null
        clearPending()
        chainRows = emptyList()
        chainContext = ""
        localQueueActive = false
        localQueueRows = emptyList()
        queuedTail = emptyList()
        rearrangedUris = emptyList()
        decorated.clear()
        decorateGeneration++
        decorateInFlight.clear()
        undecoratable.clear()
        resumeRow = -1
        advancing = false
        clusterSeen = ""
        activeSeen = ""
        engineSeen = ""
        hydrateTried.clear()
        creditsTried.clear()
        machineLearned = ""
        cluster = null
        state = ComposePlaybackState()
    }

    /**
     * Swaps the current track for its music video variant (or back), all
     * local: the audio media manifest already names the video entity
     * (video_version_uri), so no server round trip or cluster wait applies.
     * The track identity stays the audio track the whole time.
     */
    fun switchVideo(toVideo: Boolean) {
        scope.launch {
            state = state.copy(videoSwitching = true)
            if (toVideo) {
                if (videoActive()) {
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val audioUri = state.trackUri
                val episode = audioUri.startsWith("spotify:episode:")
                val allowed = if (episode) otherVideosAllowed else musicVideosAllowed
                if (!allowed) {
                    log.i("video switch blocked, the ${if (episode) "other videos" else "music videos"} switch is off")
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val hasVideo = if (episode) {
                    VideoManifests.episodeVideoKnown(audioUri) &&
                            VideoManifests.knownEpisodeVideoId(audioUri) != null
                } else {
                    decorated[audioUri]?.hasVideo == true
                }
                if ((!episode && !audioUri.startsWith("spotify:track:")) || !hasVideo) {
                    log.i("video switch ignored, '${audioUri.takeLast(12)}' has no music video")
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val at = player.positionMs
                val videoUri = if (episode) audioUri else runSuspendCatching {
                    VideoManifests.videoVersionUri(context, connect.spclientHost, audioUri)
                }.getOrNull()
                if (videoUri == null) {
                    log.w("video switch dropped, no video_version_uri for '${audioUri.takeLast(12)}'")
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val source = runSuspendCatching {
                    VideoManifests.resolve(context, connect.spclientHost, videoUri)
                }.getOrNull()
                if (source == null) {
                    log.w("video switch dropped, '${videoUri.takeLast(12)}' did not resolve")
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                log.i("video switch -> video at ${at}ms")
                // The audio engine the seamless handoff rode on is being torn
                // down: a stale marker left behind would route any failure
                // during the video into a hard advance instead of the
                // same-track fallback.
                gaplessQueuedUri = ""
                player.clearQueuedNext()
                val engaged = player.playVideo(videoUri, audioUri, source.manifest.durationMs, at)
                state = state.copy(
                    videoActive = engaged,
                    musicVideoAvailable = true,
                    videoQualities = if (engaged) {
                        source.manifest.videoProfiles.map { it.height }.distinct().sortedDescending()
                    } else {
                        emptyList()
                    },
                    videoSwitching = false,
                )
            } else {
                if (!videoActive()) {
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val audioUri = state.trackUri
                val at = player.positionMs
                val wasPlaying = player.isPlaying
                log.i("video switch -> audio at ${at}ms")
                state = state.copy(videoActive = false, videoQualities = emptyList())
                player.stopVideo()
                val cluster = connect.cluster.value
                val row = cluster?.window()?.firstOrNull { it.uri == audioUri }
                    ?: cluster?.track?.takeIf { it.uri == audioUri }
                    ?: clusterRowFor(audioUri)
                if (row == null) {
                    log.w("video switch back dropped, no row for '${audioUri.takeLast(12)}'")
                    state = state.copy(videoSwitching = false)
                    return@launch
                }
                val index = cluster?.window()?.indexOfFirst { it.uri == audioUri }?.takeIf { it >= 0 } ?: -1
                startLocal(row, state.contextUri, index, at, playing = wasPlaying)
                state = state.copy(videoSwitching = false)
            }
        }
    }

    /** The video engine gave up: back to the audio track at the last known position. */
    private fun fallbackFromVideo() {
        log.w("the video engine failed, falling back to audio")
        videoAutoSwitched += state.trackUri
        state = state.copy(videoActive = false, videoQualities = emptyList(), videoSwitching = false)
        player.stopVideo()
        scope.launch {
            val audioUri = state.trackUri
            val cluster = connect.cluster.value
            val row = cluster?.window()?.firstOrNull { it.uri == audioUri }
                ?: cluster?.track?.takeIf { it.uri == audioUri }
                ?: clusterRowFor(audioUri)
            if (row == null) {
                log.w("video fallback dropped, no row for '${audioUri.takeLast(12)}'")
                return@launch
            }
            val index = cluster?.window()?.indexOfFirst { it.uri == audioUri }?.takeIf { it >= 0 } ?: -1
            startLocal(row, state.contextUri, index, progress.positionMs, playing = state.isPlaying)
        }
    }

    private fun pipelineInfoOf(snapshot: AudioPipelineSnapshot?): PipelineInfo {
        if (snapshot == null) return PipelineInfo()
        return PipelineInfo(
            sourceKey = snapshot.sourceKey,
            mimeType = snapshot.mimeType.orEmpty(),
            codecs = snapshot.codecs.orEmpty(),
            sampleRateHz = snapshot.sampleRateHz ?: 0,
            channels = snapshot.channels ?: 0,
            bitDepth = snapshot.bitDepth ?: 0,
            decoderBitrateBps = snapshot.decoderBitrateBps ?: 0,
            declaredBitrateBps = snapshot.declaredBitrateBps ?: 0,
            declaredQuality = snapshot.declaredQuality.orEmpty(),
            fileId = snapshot.fileId.orEmpty(),
            videoId = snapshot.videoId.orEmpty(),
            hasDecoder = snapshot.mimeType != null,
        )
    }

    private fun refreshVideoFlags() {
        val uri = state.trackUri
        val active = videoActive()
        val episode = uri.startsWith("spotify:episode:")
        val available = active || when {
            episode -> otherVideosAllowed && VideoManifests.episodeVideoKnown(uri) &&
                    VideoManifests.knownEpisodeVideoId(uri) != null
            else -> musicVideosAllowed && decorated[uri]?.hasVideo == true
        }
        if (uri == videoFlagsUri && state.musicVideoAvailable == available && state.videoActive == active) return
        videoFlagsUri = uri
        state = state.copy(
            musicVideoAvailable = available,
            videoActive = active,
            videoQualities = if (active) state.videoQualities else emptyList(),
        )
        // The web player starts video episodes in video mode; mirror that here
        // once we own the stream and the episode's video file is confirmed.
        if (episode && available && !active &&
            uri !in videoAutoSwitched && player.state.value.trackUri == uri
        ) {
            videoAutoSwitched += uri
            log.i("episode '$uri' has video, switching to video automatically")
            switchVideo(true)
            return
        }
        if (!episode && available && !active && videoModePreferred &&
            uri !in videoAutoSwitched && player.state.value.trackUri == uri
        ) {
            videoAutoSwitched += uri
            log.i("video mode is the user's pick, switching '$uri' to video automatically")
            switchVideo(true)
            return
        }
        if (episode && otherVideosAllowed && !VideoManifests.episodeVideoKnown(uri) && uri != videoPrefetchUri) {
            videoPrefetchUri = uri
            scope.launch {
                runSuspendCatching { VideoManifests.episodeVideoId(context, connect.spclientHost, uri) }
                    .onFailure { log.w("episode video probe failed ${it.message}") }
                refreshVideoFlags()
            }
            return
        }
        if (available && !active && uri != videoPrefetchUri) {
            videoPrefetchUri = uri
            scope.launch {
                runSuspendCatching { VideoManifests.resolve(context, connect.spclientHost, uri) }
                    .onFailure { log.w("video prefetch failed ${it.message}") }
            }
        }
    }

    private fun videoActive(): Boolean = player.state.value.isVideo

    private fun markPending(uri: String, index: Int, context: String = "") {
        pendingTrack = uri
        pendingIndex = index
        pendingContext = context
        pendingAt = System.currentTimeMillis()
    }

    private fun clearPending() {
        pendingTrack = ""
        pendingIndex = -1
        pendingContext = ""
        pendingAt = 0L
    }

    private fun pendingActive(): Boolean =
        pendingTrack.isNotBlank() && System.currentTimeMillis() - pendingAt < PENDING_MS

    /**
     * Warms what a swipe back lands on: the row before the current one, or the
     * track this session really played last when shuffling. The manifest is
     * resolved now, so the gesture finds it cached instead of paying for a
     * round trip after it ends.
     */
    private fun prefetchBehind(contextUri: String, currentUri: String) {
        if (contextUri.isBlank() || currentUri.isBlank()) return
        if (chainContext == contextUri && chainRows.size > 1) {
            val at = chainRows.indexOf(currentUri)
            if (at > 0) prefetchRow(chainRows[at - 1])
        }
        val cluster = connect.cluster.value
        if (cluster != null && shuffleOn(cluster)) {
            val back = synchronized(shuffleOrderLock) {
                playedInShuffle.lastOrNull { it != currentUri }
            }
            if (back != null) prefetchRow(back)
        }
    }

    private fun prefetchRow(uri: String) {
        if (!uri.startsWith("spotify:track:") && !uri.startsWith("spotify:episode:")) return
        if (player.hasSourceFor(uri)) return
        if (bannedCachedUri(uri)) return
        player.prefetch(uri, connect.spclientHost)
    }

    /** Speculative manifests for playlist rows, so a tap skips that round trip. */
    suspend fun prefetchUris(uris: List<String>) {
        var wanted = 0
        for (uri in uris.distinct()) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!uri.startsWith("spotify:track:") || bannedCachedUri(uri) || player.hasSourceFor(uri)) continue
            wanted++
            player.warmVisibleTrack(uri, connect.spclientHost)
        }
        if (wanted > 0) log.i("prefetch $wanted playlist row(s)")
    }

    suspend fun playFromCluster(offset: Int = 0): Boolean {
        val cluster = connect.cluster.value
        if (cluster == null) {
            log.w("play: no cluster yet, registered=${connect.registered.value}")
            return false
        }
        val target = targetFrom(cluster, offset)
        val track = target?.track ?: cluster.track
        val index = target?.index ?: cluster.contextIndex
        log.i("playFromCluster offset=$offset anchor=${target?.anchor ?: -1} pivot=${cluster.pivot()} " +
                "ctxIdx=$index '${track.title}' uid=${track.uid.take(12)} context='${cluster.contextUri}'"
        )
        if (track.uri.startsWith("spotify:track:") || track.uri.startsWith("spotify:episode:")) {
            val artist = track.artistUri.ifBlank { artistUriOf(track.uri) }
            if (artist.isNotBlank() && ArtistBanStore.bannedCached(artist)) {
                log.i("play: '${track.uri.takeLast(12)}' blocked, artist '$artist' is banned")
                return false
            }
            player.prefetch(track.uri, connect.spclientHost)
        }
        markPending(track.uri, index, cluster.contextUri)
        val active = cluster.activeDevice
        val to = if (active != null && active.id != deviceId) active.id else ""
        if (to.isNotBlank()) {
            log.i("play: the stream stays on the remote device '${active!!.name}'")
        }
        val ok = if (track.uid.isNotBlank() && connect.playback != null) {
            val skipped = connect.skipToRow(to, track.uri, track.uid)
            if (skipped && to.isBlank()) pullMachineAfterCommand()
            skipped
        } else {
            connect.play(cluster.contextUri, track.uri, track.uid, index, targetDeviceId = to)
        }
        if (!ok) {
            clearPending()
            log.w("playFromCluster: the server refused '${track.title}', dropping the wait")
        }
        return ok
    }

    private fun modeOverrideFresh(): Boolean =
        System.currentTimeMillis() - pendingModeAt < MODE_OVERRIDE_MS

    private fun shuffleOn(cluster: ClusterState?): Boolean {
        if (modeOverrideFresh()) pendingShuffle?.let { return it }
        return cluster?.shuffle == true
    }

    private fun repeatContextOn(cluster: ClusterState?): Boolean {
        if (modeOverrideFresh()) pendingRepeatContext?.let { return it }
        return cluster?.repeatContext == true
    }

    private fun repeatTrackOn(cluster: ClusterState?): Boolean {
        if (modeOverrideFresh()) pendingRepeatTrack?.let { return it }
        return cluster?.repeatTrack == true
    }

    private fun smartOn(cluster: ClusterState?): Boolean {
        if (modeOverrideFresh()) pendingSmart?.let { return it }
        return cluster?.enhancement == ENHANCEMENT_SMART
    }

    private fun rememberModes(
        shuffle: Boolean?,
        smart: Boolean?,
        repeatContext: Boolean?,
        repeatTrack: Boolean?,
    ) {
        if (shuffle != null) pendingShuffle = shuffle
        if (smart != null) pendingSmart = smart
        if (repeatContext != null) pendingRepeatContext = repeatContext
        if (repeatTrack != null) pendingRepeatTrack = repeatTrack
        pendingModeAt = System.currentTimeMillis()
    }

    private fun smartShuffleContext(contextUri: String): Boolean =
        contextUri.startsWith("spotify:playlist:") ||
            (contextUri.startsWith("spotify:user:") && contextUri.endsWith(":collection")) ||
            contextUri == "spotify:collection:tracks"

    private fun smartAvailable(cluster: ClusterState?): Boolean =
        cluster?.canSmartShuffle == true &&
            smartShuffleContext(cluster.contextUri.ifBlank { state.contextUri })

    private fun publishModes() {
        val cluster = connect.cluster.value
        val shuffle = shuffleOn(cluster)
        val smart = smartOn(cluster)
        val repeatContext = repeatContextOn(cluster)
        val repeatTrack = repeatTrackOn(cluster)
        val shuffleMode = when {
            smart -> ShuffleMode.SMART_SHUFFLE
            shuffle -> ShuffleMode.SHUFFLE
            else -> ShuffleMode.OFF
        }
        val repeatMode = when {
            repeatTrack -> RepeatMode.REPEAT_ONE
            repeatContext -> RepeatMode.REPEAT_ALL
            else -> RepeatMode.OFF
        }
        val canShuffle = cluster?.canShuffle ?: true
        val canSmartShuffle = smartAvailable(cluster)
        val canRepeat = (cluster?.canRepeatContext ?: true) || cluster.canRepeatTrack
        val canSkipNext = repeatMode != RepeatMode.REPEAT_ONE
        val currentEnhanced = if (cluster?.track?.uri == state.trackUri && state.trackUri.isNotBlank()) {
            state.isEnhanced
        } else {
            currentTrackEnhanced(cluster)
        }
        if (state.shuffleMode != shuffleMode || state.repeatMode != repeatMode ||
            state.canShuffle != canShuffle || state.canSmartShuffle != canSmartShuffle ||
            state.canRepeat != canRepeat || state.canSkipNext != canSkipNext ||
            state.isEnhanced != currentEnhanced
        ) {
            log.i(
                "modes -> shuffle=$shuffleMode repeat=$repeatMode enhancement='${cluster?.enhancement.orEmpty()}' " +
                    "canShuffle=$canShuffle canSmart=$canSmartShuffle canRepeat=$canRepeat canSkipNext=$canSkipNext enhanced=$currentEnhanced"
            )
            state = state.copy(
                shuffleMode = shuffleMode,
                repeatMode = repeatMode,
                canShuffle = canShuffle,
                canSmartShuffle = canSmartShuffle,
                canRepeat = canRepeat,
                canSkipNext = canSkipNext,
                isEnhanced = currentEnhanced,
            )
        }
    }

    /**
     * The sparkle badge belongs to the track, not to the mode: only the rows
     * the enhance lens added carry 'enhanced_recommendation' as their provider.
     */
    private fun currentTrackEnhanced(cluster: ClusterState?): Boolean {
        if (cluster == null) return false
        val uri = cluster.track.uri
        if (uri.isBlank()) return false
        if (cluster.track.isEnhanced) return true
        if (enhancedQueue(cluster.contextUri.ifBlank { chainContext }).any { it.uri == uri && it.enhanced }) {
            return true
        }
        return cluster.window().any { it.uri == uri && it.isEnhanced } ||
            cluster.nextTracks.any { it.uri == uri && it.isEnhanced } ||
            cluster.queued.any { it.uri == uri && it.isEnhanced }
    }

    /**
     * Mirrors what the official player does right after a player command:
     * a track-playback state PUT whose answer is the server's rebuilt state
     * machine, so this device's cursor and queue follow it immediately
     * instead of waiting for the next push.
     */
    private suspend fun pullMachineAfterCommand() {
        if (remoteTarget().isNotBlank()) return
        val command = connect.playback ?: return
        val track = command.currentTrack ?: return
        val snapshot = Snapshot.of(
            command,
            DebugSource.MODIFY_CURRENT_STATE,
            positionMs = player.positionMs,
            previousPositionMs = player.positionMs,
            speed = if (player.isPlaying) 1.0 else 0.0,
            paused = !player.isPlaying,
            durationMs = player.durationMs.takeIf { it > 0L } ?: track.durationMs,
            videoOn = canvasOn,
        ) ?: return
        val accepted = connect.report(snapshot)
        log.i("command pulled the machine accepted=$accepted " +
                "sm=${connect.playback?.stateMachineId?.take(10)} " +
                "idx=${connect.playback?.stateIndex}"
        )
    }

    private suspend fun toggleShuffle(toSmart: Boolean = false) {
        val cluster = connect.cluster.value
        val target = cluster?.activeDevice?.id?.takeIf { it.isNotBlank() } ?: deviceId
        val now = shuffleOn(cluster)
        val nowSmart = smartOn(cluster)
        // Smart Shuffle needs a context that can carry the enhance lens; a
        // long-press somewhere it cannot live must not dead-end the button.
        val smartAllowed = smartAvailable(cluster) &&
            resolveLens(cluster?.contextUri.orEmpty().ifBlank { chainContext }) != null
        val enhanceWasOn = enhancedFor.isNotBlank() || cluster?.enhancement == ENHANCEMENT_SMART
        val next: Boolean
        val nextSmart: Boolean
        when {
            // A long-press toggles Smart Shuffle alone: on from plain
            // shuffle (or nothing), and off — back to plain shuffle — from
            // the enhanced walk.
            toSmart && smartAllowed -> {
                next = true
                nextSmart = !nowSmart
            }
            // The plain tap walks the full cycle: OFF -> SHUFFLE, SHUFFLE
            // -> SMART SHUFFLE where the context can carry the lens, and
            // anything on -> OFF. Where the lens cannot live, the tap from
            // plain shuffle reads as off — the one-press-off guarantee
            // holds everywhere Smart Shuffle cannot land.
            !now -> {
                next = true
                nextSmart = false
            }
            now && !nowSmart && smartAllowed -> {
                next = true
                nextSmart = true
            }
            else -> {
                next = false
                nextSmart = false
            }
        }
        log.i("shuffle toggle on '${target.take(8)}' -> $next smart=$nextSmart longPress=$toSmart")
        // When this phone's engine holds the stream, a connect-state command
        // aimed back at this device is a no-op: the cluster never made it the
        // active player (the member PUT did not carry is_active, or another
        // device's stale state still owns the slot), so the server accepts
        // the command with a 202 and nobody consumes it - update_context even
        // answers 405 "Device not active". The mode has to travel as a member
        // PUT instead: publishLocalFromEngine serialises shuffling_context and
        // context_enhancement from the remembered mode, and its answer is the
        // cluster, so the follow-up read sees the shuffled window at once.
        val remotePlayer = remoteTarget().isNotBlank()
        if (remotePlayer) {
            if (!connect.setShuffleOn(target, next, nextSmart)) {
                log.w("shuffle: '${target.take(8)}' refused the option, applying it locally anyway")
            }
        } else {
            log.i("shuffle: the local engine owns the stream, publishing the mode as member state")
        }
        rememberModes(shuffle = next, smart = nextSmart, repeatContext = null, repeatTrack = null)
        if (!nextSmart) {
            enhancedRows = emptyList()
            enhancedFor = ""
            synchronized(shuffleOrderLock) { playedSmart.clear() }
            publishQueue(connect.cluster.value)
            if (enhanceWasOn) {
                val contextUri = cluster?.contextUri.orEmpty().ifBlank { chainContext }
                if (contextUri.isNotBlank()) {
                    val dropped = connect.clearContextLens(target, contextUri)
                    log.i("shuffle: dropped the enhance lens from '${contextUri.takeLast(16)}' ok=$dropped")
                }
            }
            if (!now && next) {
                // A fresh shuffle-on rolls a new order (and retries a list
                // that failed to load) instead of resuming the last one.
                resetShuffleOrder()
                shuffleLoadFailedContext = ""
                shuffleNoticeContext = ""
            }
            // Turning the switch off must leave nothing shuffling behind.
            // The linear restore rebuilds the play order when it can run;
            // when it cannot — the playing row came from outside the
            // context's own list, the list could not be loaded — the stale
            // order is dropped instead: the chain's own rows, in their own
            // order, answer from here on. (applyShuffleOrder reassigns the
            // queue on success, so the reference surviving the call means
            // the restore never ran.)
            val staleOrder = sessionQueue
            applyShuffleOrder(next)
            if (!next && sessionQueue === staleOrder && staleOrder.isNotEmpty()) {
                sessionQueue = emptyList()
                sessionQueueContext = ""
                log.i("shuffle off: dropped ${staleOrder.size} stale shuffled row(s), the linear chain answers")
                publishQueue(connect.cluster.value)
            }
        }
        publishModes()
        if (!remotePlayer && player.hasSource) {
            // The member PUT doubles as a cluster refresh; the read below
            // then sees the order this phone just published.
            publishLocalFromEngine()
        }
        if (nextSmart && !(remotePlayer && realtimeSyncEnabled())) enhanceReset(cluster)
        delay(MODE_SETTLE_MS.milliseconds)
        runSuspendCatching { connect.refreshCluster() }
        publishModes()
    }

    private suspend fun applyShuffleOrder(
        turnOn: Boolean,
        contextUri: String = "",
        anchorUri: String = "",
    ) {
        val cluster = connect.cluster.value
        val context = contextUri.ifBlank { cluster?.contextUri.orEmpty() }
        val ownerElsewhere = remoteTarget().isNotBlank()
        if (!usableContext(context) || context.contains(":station") ||
            context.contains(":radio") || ownerElsewhere
        ) {
            log.i("shuffle order: skipped for '${context.takeLast(16)}' remote=$ownerElsewhere")
            return
        }
        val window = cluster?.window()?.filter { it.isVisible }?.map { it.uri }.orEmpty()
        val request = ++shuffleRequestSerial
        // Shuffle orders the whole list, and this phone then plays that order
        // (see shuffleOwnsOrder). The part of the list on screen or in the
        // chain is only a fallback, for a list that cannot be loaded in full.
        var fullRows = if (turnOn) shuffleRows(context) else null
        if (request != shuffleRequestSerial) {
            log.i("shuffle order: a newer request for '${context.takeLast(16)}' took over")
            return
        }
        // The list is kept for SHUFFLE_SOURCE_MS. A song added since then is
        // missing from it: fetch the list again once for that song, instead
        // of falling back to the part on screen. Only for a song the list on
        // screen shows: a queued song from elsewhere is never in the list.
        val wanted = anchorUri.ifBlank {
            pendingTrack.takeIf { pendingActive() } ?: (connect.cluster.value?.let { playingUri(it) } ?: "")
        }
        if (fullRows != null && wanted.isNotBlank() && wanted !in fullRows &&
            sameList(chainContext, context) && wanted in chainRows &&
            shuffleRefetchedFor != "$context|$wanted" &&
            System.currentTimeMillis() - shuffleSourceAt > SHUFFLE_REFETCH_AFTER_MS
        ) {
            shuffleRefetchedFor = "$context|$wanted"
            log.i("shuffle: '${wanted.takeLast(12)}' is not in the kept list, fetching it again")
            fullRows = shuffleRows(context, fresh = true) ?: fullRows
            if (request != shuffleRequestSerial) {
                log.i("shuffle order: a newer request for '${context.takeLast(16)}' took over")
                return
            }
        }
        if (turnOn && fullRows == null) {
            // Returning here instead left the shuffle button lit over an
            // unshuffled queue, and never marked the context as shuffled, so
            // every track change came back and tried the full download again.
            log.w("shuffle: '${context.takeLast(16)}' could not be loaded in full, Spotify's order follows each song")
            if (shuffleNoticeContext != context) {
                shuffleNoticeContext = context
                shuffleFallbackNoticeSignal++
            }
        }
        val rows = fullRows ?: if (chainContext == context && chainRows.size >= 2) {
            chainRows
        } else {
            chainFor().ifEmpty { window }
        }
        if (rows.size < 2) {
            log.i("shuffle order: '${context.takeLast(16)}' has ${rows.size} row(s), nothing to reorder")
            return
        }
        // Read after the load: the song may have changed while it ran.
        val live = connect.cluster.value
        val anchor = anchorUri.ifBlank {
            pendingTrack.takeIf { pendingActive() } ?: (live?.let { playingUri(it) } ?: "")
        }
        if (anchor.isBlank() || anchor !in rows) {
            log.i("shuffle order: the playing row is outside the context list, skipping")
            return
        }
        sessionQueue = if (fullRows != null) {
            // The order is kept while the list is unchanged, so a cluster
            // update or a mode change walks the same order instead of rolling
            // a new one. A fallback permutation kept for this list is
            // replaced once the whole list loads.
            if (context != shuffleOrderContext || rows != shuffleOrderRows || shuffleOrder.isEmpty() ||
                !shuffleOrderFull
            ) {
                // The playing song leads; every other occurrence stays, even duplicates.
                val remaining = rows.toMutableList()
                remaining.remove(anchor)
                // Up to 10,000 songs: ordered off the main thread.
                val order = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    remaining.shuffled()
                }
                if (request != shuffleRequestSerial) {
                    log.i("shuffle order: a newer request for '${context.takeLast(16)}' took over")
                    return
                }
                synchronized(shuffleOrderLock) {
                    shuffleOrderContext = context
                    shuffleOrderRows = rows
                    shuffleOrder = listOf(anchor) + order
                    shuffleOrderFull = true
                }
                log.i("shuffle: True Random order of ${rows.size} song(s) for '${context.takeLast(16)}', " +
                    "starting at '${anchor.takeLast(12)}'")
            }
            shuffleTail(context, rows, anchor)
        } else if (turnOn) {
            shuffleTail(context, rows, anchor)
        } else {
            rows.drop(rows.indexOf(anchor) + 1)
        }
        sessionQueueContext = context
        shuffledContext = context
        log.i("shuffle order '${context.takeLast(16)}' on=$turnOn -> ${sessionQueue.size} row(s) ahead of '${anchor.takeLast(12)}'")
        publishQueue(connect.cluster.value)
        // The rebuilt order is this device's queue now; the member PUT has to
        // carry it right away or every other client keeps the linear echo.
        if (player.hasSource) publishLocalFromEngine()
        // With gapless, crossfade or automix on, the engine may already hold
        // the next song from the old order (or none, if it asked before this
        // order existed): hand it the new order's next, or that one song
        // still plays from the old order.
        val head = sessionQueue.firstOrNull()
        if (head != null && gaplessQueuedUri != head && anchor == player.state.value.trackUri) {
            queueGaplessNext(anchor)
        }
    }

    /**
     * Every song in the shuffle order has had its turn. Handing over to the
     * server here would replay songs from Spotify's own shuffle, so repeat
     * all rolls a new True Random pass, and otherwise the list ends as any
     * list does (autoplay, when it is on).
     */
    private suspend fun finishShuffleOrder(ended: String, orderContext: String, cluster: ClusterState?) {
        if (repeatContextOn(cluster)) {
            var pass = shuffleOrderRows.shuffled()
            // A new pass does not open with the song that just played.
            if (pass.size > 1 && pass.first() == ended) {
                pass = listOf(pass[1], pass[0]) + pass.drop(2)
            }
            val start = pass.indexOfFirst { !bannedCachedUri(it) }
            if (start >= 0) {
                val first = pass[start]
                val order = listOf(first) + pass.filterIndexed { i, _ -> i != start }
                synchronized(shuffleOrderLock) { shuffleOrder = order }
                sessionQueue = order.drop(1)
                log.i("shuffle -> '${first.takeLast(12)}', a new True Random pass of " +
                    "${order.size} song(s) (repeat all)")
                playTrack(first, orderContext, -1)
                return
            }
        }
        log.i("shuffle: the order played the whole list, end of the context")
        autoplayFrom(ended)
    }

    /** Forgets the stored shuffle order, so the next one is rolled fresh. */
    private fun resetShuffleOrder() {
        synchronized(shuffleOrderLock) {
            shuffleOrderContext = ""
            shuffleOrderRows = emptyList()
            shuffleOrder = emptyList()
            shuffleOrderFull = false
        }
    }

    /**
     * The whole list to shuffle, or null when it cannot be had in full: a
     * shuffle of part of a playlist would never play the rest. Pages carry
     * their own `fetched` offset, which can differ from the playable row count.
     */
    private suspend fun shuffleRows(contextUri: String, fresh: Boolean = false): List<String>? {
        if (!fresh && sameList(shuffleSourceContext, contextUri) &&
            System.currentTimeMillis() - shuffleSourceAt < SHUFFLE_SOURCE_MS &&
            shuffleSourceRows.isNotEmpty()) return shuffleSourceRows
        if (!fresh && sameList(shuffleLoadFailedContext, contextUri) &&
            System.currentTimeMillis() - shuffleLoadFailedAt < SHUFFLE_RETRY_MS) return null
        // Join a download of this list that is already running instead of
        // starting a second one beside it.
        val running = shuffleRowsLoad
        if (running != null && running.isActive && sameList(shuffleRowsLoadContext, contextUri)) {
            return loadOrNull { running.await() }
        }
        // The download belongs to the bridge, not to the caller: a newer
        // request leaves it to finish and fill the cache for whoever asks next.
        val load = scope.async { loadShuffleRows(contextUri) }
        shuffleRowsLoad = load
        shuffleRowsLoadContext = contextUri
        return loadOrNull { load.await() }
    }

    private suspend fun loadShuffleRows(contextUri: String): List<String>? {
        val startedAt = SystemClock.elapsedRealtime()
        if (!contextUri.startsWith("spotify:playlist:") &&
            !contextUri.startsWith("spotify:collection:") &&
            !(contextUri.startsWith("spotify:user:") && contextUri.endsWith(":collection"))) {
            // Albums, artists and shows are one request; kept like a playlist
            // so a cluster update or a mode change does not fetch them again.
            val rows = loadOrNull { rowsOf(contextUri) }
            if (!rows.isNullOrEmpty()) rememberShuffleRows(contextUri, rows)
            return rows
        }

        // Only the song ids are needed: no saved-in-library lookups, which
        // were a second request for every page of a playlist.
        val first = loadOrNull { Krespot.collections.collection(context, contextUri, hydrateSaved = false) }
            ?: return shuffleLoadFailed(contextUri)
        if (first.total > SHUFFLE_ROWS_MAX) return shuffleLoadFailed(contextUri)
        val result = ArrayList<String>(maxOf(first.total, first.tracks.size))
        // Only rows that can play: a local file or a removed row in the order
        // would be a dead stop when its turn came.
        fun keep(uri: String) {
            if (uri.startsWith("spotify:track:") || uri.startsWith("spotify:episode:")) result += uri
        }
        first.tracks.forEach { keep(it.uri) }
        var offset = if (first.fetched > 0) first.fetched else first.tracks.size
        var pages = 1
        while (offset < first.total) {
            val page = loadOrNull {
                Krespot.collections.collectionMore(context, contextUri, offset, hydrateSaved = false)
            } ?: return shuffleLoadFailed(contextUri)
            if (page.fetched <= 0) return shuffleLoadFailed(contextUri)
            page.rows.forEach { keep(it.uri) }
            offset += page.fetched
            pages++
        }
        if (result.isEmpty()) return shuffleLoadFailed(contextUri)
        rememberShuffleRows(contextUri, result)
        log.i("shuffle: loaded ${result.size} song(s) of '${contextUri.takeLast(16)}' in $pages page(s), " +
            "${SystemClock.elapsedRealtime() - startedAt}ms")
        return result
    }

    private fun rememberShuffleRows(contextUri: String, rows: List<String>) {
        shuffleSourceContext = contextUri
        shuffleSourceRows = rows
        shuffleSourceAt = System.currentTimeMillis()
        if (sameList(shuffleLoadFailedContext, contextUri)) shuffleLoadFailedContext = ""
    }

    /** Whether this phone's True Random order decides what follows the current song. */
    private fun shuffleOwnsOrder(cluster: ClusterState?): Boolean {
        if (!shuffleOn(cluster) || smartOn(cluster)) return false
        if (!shuffleOrderFull) return false
        val context = chainContext.ifBlank { cluster?.contextUri.orEmpty() }
        return context.isNotBlank() && sameList(sessionQueueContext, context) &&
            sameList(shuffleOrderContext, context)
    }

    private fun shuffleLoadFailed(contextUri: String): List<String>? {
        shuffleLoadFailedContext = contextUri
        shuffleLoadFailedAt = System.currentTimeMillis()
        return null
    }

    /** A failed load reads as null; this coroutine's own cancellation still propagates. */
    private inline fun <T> loadOrNull(block: () -> T?): T? =
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    /**
     * The context's shuffle permutation, built once per row list: every later
     * recompute (a tap, a mode change, a cluster update) walks the same order
     * instead of rolling a new one, and rows already left behind stay behind.
     */
    private fun shufflePermutation(context: String, rows: List<String>): List<String> {
        if (sameList(context, shuffleOrderContext) && rows == shuffleOrderRows) return shuffleOrder
        synchronized(shuffleOrderLock) {
            val grown = if (sameList(context, shuffleOrderContext) && shuffleOrder.isNotEmpty() &&
                rows.size > shuffleOrderRows.size && shuffleOrder.all { it in rows }
            ) {
                val list = shuffleOrder.toMutableList()
                rows.filterNot { it in list }.forEach { row ->
                    if (list.isEmpty()) list.add(row) else list.add(list.indices.random(), row)
                }
                list
            } else {
                rows.shuffled()
            }
            shuffleOrderContext = context
            shuffleOrderRows = rows
            shuffleOrder = grown
            shuffleOrderFull = false
            return grown
        }
    }

    /** The rows after [anchor] in the context's shuffle permutation. */
    private fun shuffleTail(context: String, rows: List<String>, anchor: String): List<String> {
        if (rows.size < 2) return emptyList()
        // A whole-list order is walked as is; the fallback permutation of a
        // partly loaded list still grows as more of the list loads.
        if (shuffleOrderFull && context == shuffleOrderContext && shuffleOrder.isNotEmpty()) {
            val pos = shuffleOrder.indexOf(anchor)
            return if (pos >= 0) shuffleOrder.drop(pos + 1) else emptyList()
        }
        val order = shufflePermutation(context, rows)
        val at = if (anchor.isBlank()) -1 else order.indexOf(anchor)
        return if (at >= 0) order.drop(at + 1) else order.filterNot { it == anchor }
    }

    /**
     * The shuffle play history: what this device really started, in order, so
     * "previous" walks back through the shuffled order instead of the linear
     * context.
     */
    private fun noteShufflePlay(uri: String) {
        if (!uri.startsWith("spotify:track:") && !uri.startsWith("spotify:episode:")) return
        val cluster = connect.cluster.value
        val shuffle = cluster != null && shuffleOn(cluster)
        if (!shuffle) {
            if (playedInShuffle.isNotEmpty()) synchronized(shuffleOrderLock) { playedInShuffle.clear() }
            return
        }
        synchronized(shuffleOrderLock) {
            if (playedInShuffle.lastOrNull() == uri) return
            playedInShuffle.addLast(uri)
            while (playedInShuffle.size > SHUFFLE_HISTORY_MAX) playedInShuffle.removeFirst()
        }
    }

    /**
     * Tells the enhance lens that a recommendation was actually consumed: the
     * server only keeps feeding rows while the taps keep coming.
     */
    private fun sendSmartTap(uri: String, uid: String) {
        val cluster = connect.cluster.value
        val contextUri = cluster?.contextUri.orEmpty().ifBlank { chainContext }
        if (contextUri.isBlank()) return
        val row = enhancedQueue(contextUri).firstOrNull { it.uri == uri && it.enhanced }
        if (row == null) return
        scope.launch {
            val lens = resolveLens(contextUri) ?: return@launch
            val rows = SmartShuffleSource.tap(
                context,
                EncoreAuth.token(context),
                connect.spclientHost,
                lens,
                row,
            )
            log.i("smart shuffle tap on '${uri.takeLast(12)}' ok=${rows.isNotEmpty()} rows=${rows.size}")
            if (rows.isNotEmpty()) {
                val known = enhancedRows.mapTo(HashSet()) { it.uri }
                val added = rows.filter { it.uri !in known }
                // The answer re-distributes every position, so it replaces the
                // window: appending would sort rows by positions the server
                // has already moved away from.
                enhancedRows = rows
                publishQueue(connect.cluster.value)
                if (player.hasSource) publishLocalFromEngine()
                if (added.isNotEmpty()) {
                    val lensTarget = connect.cluster.value?.activeDevice?.id
                        ?.takeIf { it.isNotBlank() } ?: deviceId
                    val relensed = connect.applyContextLens(lensTarget, contextUri)
                    log.i("smart shuffle tap re-read the context through the lens ok=$relensed")
                }
            }
        }
    }

    /**
     * Hiding a recommendation tells the enhance lens through its "minus"
     * signal; the answer carries the replacement rows, and the context is
     * re-read through the lens so every client sees the swapped pick.
     */
    private fun queueHideEnhanced(uri: String) {
        if (queueEditBlocked()) return
        queueFlushHides.add(uri)
        scheduleQueueFlush()
    }

    private suspend fun runQueueHide(uri: String) {
        val cluster = connect.cluster.value
        val contextUri = cluster?.contextUri.orEmpty().ifBlank { chainContext }
        if (contextUri.isBlank()) return
        val row = enhancedQueue(contextUri).firstOrNull { it.uri == uri && it.enhanced } ?: return
        val lens = resolveLens(contextUri) ?: return
        val answer = SmartShuffleSource.minus(
            context,
            EncoreAuth.token(context),
            connect.spclientHost,
            lens,
            row,
        )
        enhancedRows = answer.filterNot { it.uri == uri }
            .ifEmpty { enhancedRows.filterNot { it.uri == uri } }
        log.i("smart shuffle minus on '${uri.takeLast(12)}' answer=${answer.size} " +
            "enhanced=${enhancedRows.count { it.enhanced }}")
        publishQueue(connect.cluster.value)
        if (player.hasSource) publishLocalFromEngine()
        val lensTarget = connect.cluster.value?.activeDevice?.id
            ?.takeIf { it.isNotBlank() } ?: deviceId
        val relensed = connect.applyContextLens(lensTarget, contextUri)
        log.i("smart shuffle minus re-read the context through the lens ok=$relensed")
    }

    private suspend fun resolveLens(contextUri: String): String? {
        if (enhanceLens.isNotBlank() && enhanceLensFor == contextUri) return enhanceLens
        val eligibility = SmartShuffleSource.eligibility(context, EncoreAuth.token(context), contextUri)
        if (!eligibility.canSmartShuffle || eligibility.lensUri.isBlank()) {
            log.i("smart shuffle: '$contextUri' is not eligible")
            return null
        }
        enhanceLens = eligibility.lensUri
        enhanceLensFor = contextUri
        return enhanceLens
    }

    private suspend fun enhanceReset(cluster: ClusterState?): Boolean {
        val contextUri = cluster?.contextUri.orEmpty().ifBlank { chainContext }
        if (contextUri.isBlank()) return false
        val lens = resolveLens(contextUri) ?: return false
        enhanceInFlight = true
        scope.launch {
            try {
                val rows = SmartShuffleSource.reset(context, EncoreAuth.token(context), connect.spclientHost, lens)
                if (!smartOn(connect.cluster.value)) return@launch
                enhancedRows = rows
                enhancedFor = contextUri
                synchronized(shuffleOrderLock) { playedSmart.clear() }
                log.i("smart shuffle reset on '${lens.takeLast(24)}' rows=${rows.size} " +
                    "enhanced=${rows.count { it.enhanced }}")
                val lensTarget = connect.cluster.value?.activeDevice?.id
                    ?.takeIf { it.isNotBlank() } ?: deviceId
                val relensed = connect.applyContextLens(lensTarget, contextUri)
                log.i("smart shuffle re-read the context through the lens ok=$relensed")
                publishQueue(connect.cluster.value)
                if (player.hasSource) publishLocalFromEngine()
            } finally {
                enhanceInFlight = false
            }
        }
        return true
    }

    /**
     * The enhanced answer in the server's own shuffle order: the lens hands
     * every row (playlist track and recommendation alike) a distribution
     * position, so sorting by it interleaves the two exactly like the
     * official queue does. A signal answer that comes back without
     * positions lists its recommendations as one block behind the playlist
     * rows; those are interleaved locally at the answer's own pick ratio
     * instead, so the queue never renders a block.
     */
    private fun enhancedQueue(contextUri: String): List<SmartShuffleRow> {
        if (contextUri.isBlank() || !sameList(contextUri, enhancedFor)) return emptyList()
        val rows = enhancedRows
        if (rows.size < 2) return rows
        val positioned = rows.filter { it.distribution >= 0.0 }.sortedBy { it.distribution }
        val loose = rows.filter { it.distribution < 0.0 }
        if (loose.isEmpty()) return positioned
        if (positioned.isEmpty()) return interleaveEnhanced(rows)
        val woven = ArrayList<SmartShuffleRow>(rows.size)
        var looseAt = 0
        positioned.forEachIndexed { index, row ->
            woven += row
            while (looseAt < loose.size &&
                (looseAt + 1) * positioned.size / (loose.size + 1) == index + 1
            ) {
                woven += loose[looseAt++]
            }
        }
        while (looseAt < loose.size) woven += loose[looseAt++]
        return woven
    }

    private fun interleaveEnhanced(rows: List<SmartShuffleRow>): List<SmartShuffleRow> {
        val base = rows.filterNot { it.enhanced }
        val picks = rows.filter { it.enhanced }
        if (base.isEmpty() || picks.isEmpty()) return rows
        val stride = (base.size / picks.size).coerceAtLeast(1)
        val order = ArrayList<SmartShuffleRow>(rows.size)
        var pickAt = 0
        base.forEachIndexed { index, row ->
            order += row
            if ((index + 1) % stride == 0 && pickAt < picks.size) {
                order += picks[pickAt++]
            }
        }
        while (pickAt < picks.size) order += picks[pickAt++]
        return order
    }

    /**
     * The rows after the playing one, in the queue's own order. Smart shuffle
     * is a cursor over the interleaved rows, not a pool of unheard tracks:
     * skipping from B lands on whatever follows B (A stays behind it), so
     * playlist tracks and recommendations both come up in the order the
     * queue shows. Every signal answer replaces the whole window, so the
     * cursor keeps following the server's own order.
     */
    private fun enhancedUpcoming(contextUri: String, current: String): List<SmartShuffleRow> {
        val rows = enhancedQueue(contextUri)
        if (rows.isEmpty()) return emptyList()
        val consumed = synchronized(shuffleOrderLock) { playedSmart.toHashSet() }
        val at = rows.indexOfFirst { it.uri == current }
        if (at < 0) {
            // The playing track is not in the lens answer (it predates the
            // enhance session): everything the server positioned is ahead,
            // except the rows this session already played.
            val ahead = rows.filter { it.uri != current && it.uri !in consumed }
            return ahead.ifEmpty { rows.filter { it.uri != current } }
        }
        val after = rows.drop(at + 1).filter { it.uri !in consumed }
        return after.ifEmpty {
            // The cursor sits on the last row: the tail rows the taps fed in
            // after it are still worth offering before starting over.
            val unpositioned = rows.filter {
                it.distribution < 0.0 && it.uri != current && it.uri !in consumed
            }
            when {
                unpositioned.isNotEmpty() -> unpositioned
                else -> rows.filter { it.uri != current && it.uri !in consumed }
                    .ifEmpty { rows.filter { it.uri != current } }
            }
        }
    }

    /**
     * A cold start restores the modes from the cluster but not the enhance
     * session: the first play in a smart context re-arms the lens and pulls
     * a fresh enhanced queue.
     */
    private fun rearmSmart(contextUri: String) {
        if (enhanceInFlight || contextUri.isBlank() || !smartShuffleContext(contextUri)) return
        if (enhancedQueue(contextUri).isNotEmpty()) return
        if (!smartOn(connect.cluster.value)) return
        enhanceInFlight = true
        scope.launch {
            try {
                val lens = resolveLens(contextUri) ?: return@launch
                val target = connect.cluster.value?.activeDevice?.id?.takeIf { it.isNotBlank() } ?: deviceId
                val ok = connect.setShuffleOn(target, value = true, smart = true)
                if (!ok) {
                    log.w("smart shuffle re-arm: the server refused the options")
                    return@launch
                }
                val rows = SmartShuffleSource.reset(context, EncoreAuth.token(context), connect.spclientHost, lens)
                if (!smartOn(connect.cluster.value)) return@launch
                enhancedRows = rows
                enhancedFor = contextUri
                synchronized(shuffleOrderLock) { playedSmart.clear() }
                log.i("smart shuffle re-armed on '${contextUri.takeLast(16)}' " +
                    "rows=${rows.size} enhanced=${rows.count { it.enhanced }}"
                )
                publishQueue(connect.cluster.value)
                if (player.hasSource) publishLocalFromEngine()
            } finally {
                enhanceInFlight = false
            }
        }
    }

    private suspend fun toggleRepeat() {
        val cluster = connect.cluster.value
        val target = cluster?.activeDevice?.id?.takeIf { it.isNotBlank() } ?: deviceId
        val nowContext = repeatContextOn(cluster)
        val nowTrack = repeatTrackOn(cluster)
        val nextContext: Boolean
        val nextTrack: Boolean
        when {
            !nowContext && !nowTrack -> {
                nextContext = true
                nextTrack = false
            }
            nowContext -> {
                nextContext = false
                nextTrack = true
            }
            else -> {
                nextContext = false
                nextTrack = false
            }
        }
        log.i("repeat toggle on '${target.take(8)}' -> context=$nextContext track=$nextTrack")
        // Same rule as the shuffle toggle: a connect-state command aimed back
        // at this device is a no-op while the local engine owns the stream,
        // so the mode travels as a member PUT instead - its answer is the
        // cluster, and the follow-up read sees the mode at once.
        val remotePlayer = remoteTarget().isNotBlank()
        if (remotePlayer) {
            if (!connect.setRepeatOn(target, nextContext, nextTrack)) {
                log.w("repeat: '${target.take(8)}' refused the option, applying it locally anyway")
            }
        } else {
            log.i("repeat: the local engine owns the stream, publishing the mode as member state")
        }
        rememberModes(shuffle = null, smart = null, repeatContext = nextContext, repeatTrack = nextTrack)
        publishModes()
        if (!remotePlayer && player.hasSource) {
            publishLocalFromEngine()
            replanGaplessNext()
        }
        delay(MODE_SETTLE_MS.milliseconds)
        runSuspendCatching { connect.refreshCluster() }
        publishModes()
    }

    private suspend fun toggle() {
        val cluster = connect.cluster.value
        val active = cluster?.activeDevice
        if (active != null && active.id != deviceId) {
            toggleRemote(cluster, active)
            return
        }
        val command = connect.playback
        if (command == null) {
            toggleLocal()
            return
        }
        if (!player.hasSource) {
            val track = command.currentTrack
            if (track == null) {
                log.w("toggle: no track to start")
                return
            }
            if (remoteTarget().isNotBlank()) {
                log.i("toggle: another device is playing, this one stays quiet")
                return
            }
            // A parked freeze point beats the cluster's last-reported spot:
            // it is where a stream that died actually stopped, and the
            // replay owes the listener that spot, not wherever the last
            // periodic report happened to land. The cluster's snapshot
            // follows — the spot the screen itself shows — because the
            // server keeps the last state it heard, and a session that died
            // offline leaves it holding "playing at the seek" while the
            // screen rightly paints the raw spot; the state machine's launch
            // pad only backs them up.
            val from = resumePositionFor(state.trackUri)
                ?: cluster?.takeIf { it.track.uri == track.uri }
                    ?.let(::presentedPositionOf)?.takeIf { it > 0L }
                ?: command.currentState?.initialPositionMs
                ?: 0L
            log.i("toggle: nothing loaded, starting '${track.name}' from=${from}ms")
            player.play(track, connect.spclientHost, from)
            return
        }
        if (streamFailedUri.isNotBlank() && !player.isPlaying) {
            // The engine sits on a corpse after a stream failure and
            // resume() answers nothing there; replay the failed track where
            // it froze - the same one the screen now names - so the controls
            // never strand on a paused stream that cannot start.
            val track = command.currentTrack?.takeIf { it.uri == state.trackUri }
            if (track != null && remoteTarget().isBlank()) {
                val at = resumePositionFor(state.trackUri) ?: player.positionMs
                streamFailedUri = ""
                log.i("toggle: the failed '${track.name}' replays from ${at}ms")
                player.play(track, connect.spclientHost, at)
                return
            }
        }
        if (!player.isPlaying && resumeUri == state.trackUri && resumeAt > 0L) {
            // The engine sits idle after a stream failure and resume() is a
            // no-op there; replay the source at the parked freeze point so a
            // weak-network stall restarts where it froze, not at 0:00.
            val track = command.currentTrack
            val at = resumePositionFor(state.trackUri) ?: resumeAt
            if (track != null && track.uri == state.trackUri && remoteTarget().isBlank()) {
                log.i("toggle: the stalled '${track.name}' replays from ${at}ms")
                player.play(track, connect.spclientHost, at)
                return
            }
        }
        val wasPlaying = player.isPlaying
        if (wasPlaying) player.pause() else player.resume()
        val source = if (wasPlaying) DebugSource.PAUSE else DebugSource.RESUME
        val snapshot = Snapshot.of(
            command,
            source,
            positionMs = player.positionMs,
            speed = if (wasPlaying) 0.0 else 1.0,
            paused = wasPlaying,
            videoOn = canvasOn,
        )
        if (snapshot == null) {
            log.w("toggle: no snapshot")
            return
        }
        log.i("toggle -> paused=$wasPlaying source=$source pos=${player.positionMs}")
        connect.report(snapshot)
    }

    /** Arms, re-arms or cancels the sleep timer; the bridge owns the countdown
     * so it survives recomposition and keeps ticking while the app idles. */
    private fun sleepTimer(option: SleepTimerOption) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepEndOfTrackArmed = false
        sleepArmedTrackUri = ""
        when (option) {
            SleepTimerOption.Off -> {
                state = if (state.sleepTimer == null) state
                else state.copy(sleepTimer = null, sleepTimerEndsAtMs = 0L)
                log.i("sleep timer off")
            }
            SleepTimerOption.EndOfTrack -> {
                sleepEndOfTrackArmed = true
                sleepArmedTrackUri = state.trackUri
                state = state.copy(sleepTimer = option, sleepTimerEndsAtMs = 0L)
                log.i("sleep timer armed at the end of '${state.trackUri.takeLast(12)}'")
            }
            is SleepTimerOption.Timed -> {
                val endsAtMs = System.currentTimeMillis() + option.minutes * 60_000L
                state = state.copy(sleepTimer = option, sleepTimerEndsAtMs = endsAtMs)
                log.i("sleep timer armed for ${option.minutes} minutes")
                sleepTimerJob = scope.launch {
                    fadeOutSleepWindow(endsAtMs)
                    log.i("sleep timer fired after ${option.minutes}m")
                    fireSleepTimer()
                    state = state.copy(sleepTimer = null, sleepTimerEndsAtMs = 0L)
                }
            }
        }
    }

    private suspend fun fireSleepTimer() {
        if (!state.isPlaying) return
        val active = connect.cluster.value?.activeDevice
        if (active != null && active.id != deviceId) {
            toggle()
            return
        }
        if (player.hasSource) {
            player.pause()
            reportPaused()
        }
    }

    private suspend fun fadeOutSleepWindow(endsAtMs: Long) {
        var faded = false
        try {
            while (true) {
                val remaining = endsAtMs - System.currentTimeMillis()
                if (remaining <= 0L) return
                if (remaining > SLEEP_FADE_MS) {
                    delay(remaining - SLEEP_FADE_MS)
                    continue
                }
                val active = connect.cluster.value?.activeDevice
                val remote = active != null && active.id != deviceId
                if (remote || !player.hasSource) {
                    delay(SLEEP_FADE_TICK_MS)
                    continue
                }
                faded = true
                val duration = player.durationMs
                val trackLeftMs = if (duration > 0L) duration - player.positionMs else -1L
                if (trackLeftMs in 0..remaining && !sleepEndOfTrackArmed) {
                    sleepEndOfTrackArmed = true
                    sleepArmedTrackUri = state.trackUri
                    log.i("sleep timer: '${state.trackUri.takeLast(12)}' ends inside the fade " +
                            "window, letting it run out instead of advancing"
                    )
                }
                val stopInMs = if (trackLeftMs in 0..remaining) trackLeftMs else remaining
                player.duck((stopInMs.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f))
                delay(SLEEP_FADE_TICK_MS)
            }
        } finally {
            if (faded) player.duck(1f)
        }
    }

    private suspend fun toggleRemote(cluster: ClusterState, active: ConnectDevice) {
        connect.refreshCluster()
        val fresh = connect.cluster.value ?: cluster
        val playing = fresh.isPlaying
        log.i("toggle on the remote device '" + active.name + "', the cluster says it is " +
                (if (playing) "playing" else "paused")
        )
        val ok = connect.setPausedOn(active.id, playing)
        if (!ok) {
            log.w("toggle: '" + active.name + "' refused the command")
            return
        }
        rememberRemoteIntent(!playing)
        val at = fresh.positionNow()
        val duration = fresh.durationMs.takeIf { it > 0L } ?: progress.durationMs
        state = state.copy(isPlaying = !playing)
        progress.set(at, duration)
        delay(SKIP_SETTLE_MS.milliseconds)
        connect.refreshCluster()
    }

    /** Uris with a queue add still in flight; a double tap and a dealer
     * echo used to send the command twice for the same track. Main-thread only. */
    private val queueAddsInFlight = HashSet<String>()

    private fun queueAdd(uri: String, fromRemote: Boolean = false) {
        if (uri.isBlank()) return
        if (queueEditBlocked(fromRemote)) return
        if (!queueAddsInFlight.add(uri)) {
            log.i("queue += '$uri' already in flight, not sending the command twice")
            return
        }
        if (queuedTail.none { it.uri == uri }) {
            queuedTail = queuedTail + TrackItem(title = "", artist = "", uri = uri)
        }
        // A standing arrangement absorbs the row where the tail
        // write seats it: after the queued section, before the
        // context rows.
        if (rearrangedUris.isNotEmpty() && uri !in rearrangedUris) {
            val seatedAfter = state.queue.map { it.uri }.toHashSet()
            val at = rearrangedUris.indexOfLast { it in seatedAfter } + 1
            rearrangedUris = rearrangedUris.subList(0, at) + uri +
                rearrangedUris.subList(at, rearrangedUris.size)
        }
        publishQueue(connect.cluster.value)
        if (fromRemote) {
            queueAddsInFlight.remove(uri)
            scheduleDecorate(listOf(uri))
            if (realtimeSyncEnabled() && player.hasSource) scope.launch { publishLocalFromEngine() }
            return
        }
        queueFlushAdds.add(uri)
        scheduleQueueFlush()
    }

    private suspend fun runQueueAdd(uri: String) {
        try {
            val bannedArtist = artistUriOf(uri).takeIf { it.isNotBlank() }
            if (bannedArtist != null && ArtistBanStore.banned(context, bannedArtist)) {
                log.i("queue: '$uri' refused, artist '$bannedArtist' is banned")
                queuedTail = queuedTail.filterNot { it.uri == uri }
                rearrangedUris = rearrangedUris.filterNot { it == uri }
                publishQueue(connect.cluster.value)
                return
            }
            val target = queueCommandTarget()
            var added = connect.addToQueue(uri, target)
            if (!added) {
                connect.refreshCluster()
                delay(QUEUE_RETRY_MS.milliseconds)
                added = connect.addToQueue(uri, target)
            }
            log.i("queue += '$uri' ok=$added")
            val cluster = connect.cluster.value
            val written = added || (cluster != null && writeQueue(queueTailUris(uri), cluster))
            if (!added && cluster != null) log.i("queue += '$uri' through set_queue ok=$written")
            if (!written) {
                queuedTail = queuedTail.filterNot { it.uri == uri }
                rearrangedUris = rearrangedUris.filterNot { it == uri }
                publishQueue(cluster)
                return
            }
            if (added) {
                // add_to_queue means "play next" to the server: the row lands
                // at the FRONT of next_tracks, which reads as newest-on-top
                // in the queue. Re-seat it at the tail so the order stays
                // oldest first, the way every client shows Add to Queue.
                connect.refreshCluster(force = true)
                val landed = connect.cluster.value
                val landedQueued = landed?.queued.orEmpty()
                if (landed != null &&
                    landedQueued.indexOfLast { it.uri == uri } in 0 until landedQueued.size - 1
                ) {
                    moveQueuedRowToTail(uri, landed, landedQueued)
                }
            }
            publishQueue(connect.cluster.value)
            if (realtimeSyncEnabled() && player.hasSource && remoteTarget().isBlank()) {
                publishLocalFromEngine()
            }
            connect.refreshCluster()
            scheduleDecorate(listOf(uri))
        } finally {
            queueAddsInFlight.remove(uri)
        }
    }

    /**
     * "Play next" the way the web player sends it: play_as_next_in_queue
     * seats the row at the front of next_tracks, so unlike queueAdd there is
     * no re-seat at the tail - the front is exactly where the row belongs.
     */
    private fun queueAddNext(uri: String, fromRemote: Boolean = false) {
        if (uri.isBlank()) return
        if (queueEditBlocked(fromRemote)) return
        if (!queueAddsInFlight.add(uri)) {
            log.i("queue next '$uri' already in flight, not sending the command twice")
            return
        }
        queuedTail = listOf(TrackItem(title = "", artist = "", uri = uri)) +
            queuedTail.filterNot { it.uri == uri }
        // A standing arrangement seats the row at its very front,
        // where play-as-next lands it on the server.
        if (rearrangedUris.isNotEmpty() && uri !in rearrangedUris) {
            rearrangedUris = listOf(uri) + rearrangedUris
        }
        publishQueue(connect.cluster.value)
        if (fromRemote) {
            queueAddsInFlight.remove(uri)
            scheduleDecorate(listOf(uri))
            if (realtimeSyncEnabled() && player.hasSource) scope.launch { publishLocalFromEngine() }
            return
        }
        queueFlushNexts.add(uri)
        scheduleQueueFlush()
    }

    private suspend fun runQueueAddNext(uri: String) {
        try {
            val bannedArtist = artistUriOf(uri).takeIf { it.isNotBlank() }
            if (bannedArtist != null && ArtistBanStore.banned(context, bannedArtist)) {
                log.i("queue next: '$uri' refused, artist '$bannedArtist' is banned")
                queuedTail = queuedTail.filterNot { it.uri == uri }
                rearrangedUris = rearrangedUris.filterNot { it == uri }
                publishQueue(connect.cluster.value)
                return
            }
            val target = queueCommandTarget()
            var added = connect.playAsNext(uri, target)
            if (!added) {
                connect.refreshCluster()
                delay(QUEUE_RETRY_MS.milliseconds)
                added = connect.playAsNext(uri, target)
            }
            log.i("queue next '$uri' ok=$added")
            val cluster = connect.cluster.value
            val written = added || (cluster != null && writeQueue(queueNextUris(uri), cluster))
            if (!added && cluster != null) log.i("queue next '$uri' through set_queue ok=$written")
            if (!written) {
                queuedTail = queuedTail.filterNot { it.uri == uri }
                rearrangedUris = rearrangedUris.filterNot { it == uri }
                publishQueue(cluster)
                return
            }
            publishQueue(connect.cluster.value)
            if (realtimeSyncEnabled() && player.hasSource && remoteTarget().isBlank()) {
                publishLocalFromEngine()
            }
            connect.refreshCluster()
            scheduleDecorate(listOf(uri))
        } finally {
            queueAddsInFlight.remove(uri)
        }
    }

    /**
     * Clear queue: the member PUT is the leg that works. The connect-state
     * machine never applies this device's set_queue (it relays the command
     * back and the handler skips it as its own echo), so the clear publishes
     * the cleaned window FIRST - with the padding suppressed, or the machine's
     * still-present rows would ride the PUT right back - and only then sends
     * the set_queue over the context rows as a belt. The publish's own
     * response is the cluster: the echo check right after it tells whether
     * the rows really left the machine without a second read.
     */
    private suspend fun clearQueue(cluster: ClusterState): Boolean {
        val window = cluster.window()
        val anchor = window.indexOfFirst { it.uri == state.trackUri }
        val prevRows = if (anchor > 0) {
            window.take(anchor).takeLast(PREV_TRACKS_MAX)
        } else {
            cluster.prevTracks.reversed().takeLast(PREV_TRACKS_MAX)
        }
        val nextRows = cluster.nextTracks.filterNot { it.isQueued }
        val targets = cluster.queued.mapTo(HashSet()) { it.uri }
        // The connect-state machine does not apply this device's commands:
        // a set_queue from this device is relayed right back and skipped as
        // its own echo (the dealer log says so), and the same command from a
        // foreign device is refused outright. The member PUT is the only
        // write the machine honors, so the clean publish goes FIRST and the
        // set_queue stays behind as a belt. The PUT pads its window with the
        // machine's rows the local queue no longer names, so the suppression
        // must be up before it fires or the cleared rows ride right back.
        connect.queueSuppressUris = targets
        // The clear supersedes any sheet edit still in flight: without the
        // bump a slow reorder rollback would resurrect the rows the clear
        // just dropped.
        queueEditSerial++
        var ok = true
        var settled = targets.isEmpty()
        try {
            if (targets.isNotEmpty()) {
                publishLocalFromEngine()
                val echoed = connect.cluster.value
                val leftOnMachine = echoed?.queued?.count { it.uri in targets } ?: targets.size
                log.i("queue clear: the publish left $leftOnMachine of ${targets.size} " +
                        "queued row(s) on the machine")
                settled = leftOnMachine == 0
            }
            if (!settled) {
                ok = connect.clearQueue(nextRows, prevRows)
                if (ok) publishLocalFromEngine()
            }
            // The rows are only really gone once the machine stops echoing
            // them; until then re-send the command from the machine's current
            // state and re-publish the cleared window. Rows queued after this
            // clear started are not this clear's to drop.
            var tries = CLEAR_SETTLE_TRIES
            while (ok && !settled && tries-- > 0) {
                delay(QUEUE_SETTLE_STEP_MS)
                if (!connect.refreshCluster(force = true)) continue
                val at = connect.cluster.value ?: continue
                settled = at.queued.none { it.uri in targets }
                if (!settled) {
                    val retry = at.nextTracks.filterNot { it.isQueued && it.uri in targets }
                    ok = connect.setQueue(retry, at.prevTracks.reversed().takeLast(PREV_TRACKS_MAX))
                    if (ok) publishLocalFromEngine()
                }
            }
            if (ok && !settled) {
                log.w("queue clear: the machine kept its queued row(s) after " +
                        "${CLEAR_SETTLE_TRIES - tries - 1} settle trie(s)")
                ok = false
            }
        } finally {
            // A thrown network call must not leave the suppression behind:
            // the rows it hides would never ride the padding home again.
            connect.queueSuppressUris = emptySet()
        }
        log.i("queue cleared ok=$ok, ${nextRows.size} context row(s) kept")
        if (ok) {
            queuedTail = emptyList()
            rearrangedUris = emptyList()
            pendingQueueOrder = emptyList()
            pendingQueueRows = emptyList()
            pendingContextRows = emptyList()
            // Clearing the queue drops the songs the user queued; the shuffle
            // order of the list itself stays. Replacing it with the server's
            // next rows put Spotify's order (a few dozen songs) in its place.
            if (!shuffleOwnsOrder(cluster)) {
                sessionQueue = nextRows.filter { it.isVisible }.map { it.uri }
                sessionQueueContext = cluster.contextUri
            }
        }
        return ok
    }

    private suspend fun onRemoteCommand(command: RemoteCommand) {
        if (command.isTransfer) return
        when (command.endpoint) {
            "pause" -> {
                if (!player.hasSource) return
                if (player.isPlaying) player.pause()
                reportPaused()
            }
            "resume" -> {
                if (!player.hasSource) return
                if (!player.isPlaying) player.resume()
                reportResumed()
            }
            "skip_next" -> skipTo(true)
            "skip_prev" -> skipTo(false)
            "seek_to" -> {
                if (command.seekToMs < 0L || !player.hasSource) return
                val duration = player.durationMs.takeIf { it > 0L } ?: progress.durationMs
                val target = if (duration > 0L) command.seekToMs.coerceIn(0L, duration) else command.seekToMs
                progress.set(target, duration)
                player.seekTo(target)
                publishLocalFromEngine(target)
            }
            "set_shuffling_context" -> {
                val value = command.value ?: return
                if (command.sentByDeviceId == deviceId) {
                    // Echo of this device's own set_options: the mode change
                    // already went out with the toggle, treating the dealer
                    // bounce as a new instruction re-runs it (and flips it
                    // straight back when the cluster state is still old).
                    log.i("set_shuffling_context echo of this device's own command, the toggle covers it")
                    return
                }
                if (shuffleOn(connect.cluster.value) != value) toggleShuffle()
            }
            "set_repeating_context" -> {
                val value = command.value ?: return
                if (command.sentByDeviceId == deviceId) {
                    log.i("set_repeating_context echo of this device's own command, the setter covers it")
                    return
                }
                setRepeatExplicit(context = value, track = null)
            }
            "set_repeating_track" -> {
                val value = command.value ?: return
                if (command.sentByDeviceId == deviceId) {
                    log.i("set_repeating_track echo of this device's own command, the setter covers it")
                    return
                }
                setRepeatExplicit(context = null, track = value)
            }
            "set_options" -> {
                if (command.sentByDeviceId == deviceId) {
                    log.i("set_options echo of this device's own command, the setter covers it")
                    return
                }
                command.shuffle?.let { if (shuffleOn(connect.cluster.value) != it) toggleShuffle() }
                if (command.repeatContext != null || command.repeatTrack != null) {
                    setRepeatExplicit(context = command.repeatContext, track = command.repeatTrack)
                }
            }
            "add_to_queue" -> {
                val uri = command.trackUri
                when {
                    uri.isBlank() -> Unit
                    command.sentByDeviceId == deviceId ->
                        log.i("add_to_queue echo of this device's own command, the local add already covers it")
                    else -> queueAdd(uri, fromRemote = realtimeSyncEnabled())
                }
            }
            "play_as_next_in_queue" -> {
                val uri = command.trackUri
                when {
                    uri.isBlank() -> Unit
                    command.sentByDeviceId == deviceId ->
                        log.i("play_as_next_in_queue echo of this device's own command, the local add already covers it")
                    else -> queueAddNext(uri, fromRemote = realtimeSyncEnabled())
                }
            }
            "skip_to" -> {
                val uri = command.trackUri
                when {
                    command.sentByDeviceId == deviceId ->
                        log.i("skip_to echo of this device's own command, the pushed machine owns it")
                    uri.isBlank() -> Unit
                    player.state.value.trackUri == uri -> Unit
                    else -> {
                        log.i("skip_to from '${command.sentByDeviceId.take(8)}' to '${uri.takeLast(12)}'")
                        playTrack(
                            uri,
                            chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() },
                            -1,
                        )
                    }
                }
            }
            "set_queue" -> {
                if (realtimeSyncEnabled() && command.sentByDeviceId != deviceId && command.nextTracks.isNotEmpty()) {
                    val visible = command.nextTracks.filter { it.isVisible }
                    pendingQueueOrder = emptyList()
                    pendingQueueRows = emptyList()
                    pendingContextRows = emptyList()
                    queuedTail = visible.filter { it.isQueued }.map { it.asTrackItem() }
                    val contextRows = visible.filterNot { it.isQueued }.map { it.uri }
                    val activeContext = chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() }
                    if (activeContext.isNotBlank()) {
                        sessionQueue = contextRows
                        sessionQueueContext = activeContext
                    }
                    rearrangedUris = visible.map { it.uri }
                    publishQueue(connect.cluster.value)
                    if (player.hasSource) {
                        scope.launch { publishLocalFromEngine() }
                    }
                } else {
                    scope.launch { runSuspendCatching { connect.refreshCluster(force = true) } }
                }
            }
            else -> log.i("remote command '${command.endpoint}' is not handled here yet")
        }
    }

    private suspend fun setRepeatExplicit(context: Boolean?, track: Boolean?) {
        if (context == null && track == null) return
        val cluster = connect.cluster.value
        val target = cluster?.activeDevice?.id?.takeIf { it.isNotBlank() } ?: deviceId
        val nextContext = context ?: repeatContextOn(cluster)
        val nextTrack = track ?: repeatTrackOn(cluster)
        if (nextContext == repeatContextOn(cluster) && nextTrack == repeatTrackOn(cluster)) return
        log.i("repeat set on '${target.take(8)}' -> context=$nextContext track=$nextTrack")
        // Same rule as the shuffle toggle: a command aimed at this device
        // changes nothing while another member owns (or nobody owns) the
        // player slot, so the local engine's mode travels as member state.
        val remotePlayer = remoteTarget().isNotBlank()
        if (remotePlayer) {
            if (!connect.setRepeatOn(target, nextContext, nextTrack)) {
                log.w("repeat: '${target.take(8)}' refused the option, applying it locally anyway")
            }
        } else {
            log.i("repeat: the local engine owns the stream, publishing the mode as member state")
        }
        rememberModes(shuffle = null, smart = null, repeatContext = nextContext, repeatTrack = nextTrack)
        publishModes()
        if (!remotePlayer && player.hasSource) {
            publishLocalFromEngine()
            replanGaplessNext()
        }
        delay(MODE_SETTLE_MS.milliseconds)
        runSuspendCatching { connect.refreshCluster() }
        publishModes()
    }

    /** Apply the account video switches; an active video of a switched-off kind drops back to audio. */
    fun setVideoPolicy(musicVideos: Boolean, otherVideos: Boolean) {
        if (musicVideosAllowed == musicVideos && otherVideosAllowed == otherVideos) return
        musicVideosAllowed = musicVideos
        otherVideosAllowed = otherVideos
        log.i("video policy music=$musicVideos other=$otherVideos")
        val episode = state.trackUri.startsWith("spotify:episode:")
        if (videoActive() && (if (episode) !otherVideosAllowed else !musicVideosAllowed)) {
            scope.launch {
                log.i("video policy drops the active video to audio")
                switchVideo(false)
            }
        } else {
            refreshVideoFlags()
        }
    }

    /** Toggle the canvas loop and push it into the next playback state report. */
    fun setCanvas(on: Boolean) {
        canvasOn = on
        log.i("canvas $on")
        scope.launch {
            val command = connect.playback ?: return@launch
            if (!player.hasSource) {
                log.i("canvas $on noted, this device is not the one playing")
                return@launch
            }
            val at = player.positionMs
            val snapshot = Snapshot.of(
                command,
                DebugSource.SEEK,
                positionMs = at,
                previousPositionMs = at,
                speed = if (player.isPlaying) 1.0 else 0.0,
                paused = !player.isPlaying,
                videoOn = on,
            ) ?: return@launch
            val accepted = connect.report(snapshot)
            log.i("canvas $on reported accepted=$accepted")
        }
    }

    private suspend fun reportPaused() {
        val command = connect.playback
        if (command == null) {
            if (player.hasSource && remoteTarget().isBlank()) {
                log.i("focus pause: no command, publishing the local state")
                publishLocalFromEngine(playing = false)
            } else {
                log.i("focus pause: no command, nothing to report")
            }
            return
        }
        val snapshot = Snapshot.of(
            command,
            DebugSource.PAUSE,
            positionMs = player.positionMs,
            speed = 0.0,
            paused = true,
            videoOn = canvasOn,
        )
        if (snapshot == null) {
            log.w("focus pause: no snapshot")
            return
        }
        val accepted = connect.report(snapshot)
        connect.melody.speed(false)
        log.i("focus pause reported accepted=$accepted pos=${player.positionMs}")
    }

    private suspend fun reportResumed() {
        val command = connect.playback
        if (command == null) {
            if (player.hasSource && remoteTarget().isBlank()) {
                log.i("focus resume: no command, publishing the local state")
                publishLocalFromEngine(playing = true)
            } else {
                log.i("focus resume: no command, nothing to report")
            }
            return
        }
        val snapshot = Snapshot.of(
            command,
            DebugSource.RESUME,
            positionMs = player.positionMs,
            speed = 1.0,
            paused = false,
            videoOn = canvasOn,
        )
        if (snapshot == null) {
            log.w("focus resume: no snapshot")
            return
        }
        val accepted = connect.report(snapshot)
        connect.melody.speed(true)
        log.i("focus resume reported accepted=$accepted pos=${player.positionMs}")
    }

    /** What we last told a remote device to do, so a stale cluster read cannot undo it. */
    @Volatile
    private var remoteIntentPlaying: Boolean? = null

    @Volatile
    private var remoteIntentAt = 0L

    /**
     * Elapsed stamp of the handoff this phone gave its stream away on. While
     * it is fresh the claim loop stays quiet: the engine has just been paused
     * and the other device's state may not read as live yet, and claiming the
     * slot back by publishing in that window is exactly the steal the handoff
     * was supposed to avoid.
     */
    @Volatile
    private var handoffAwayAt = 0L

    private fun handoffAwayInFlight(): Boolean =
        handoffAwayAt > 0L &&
                SystemClock.elapsedRealtime() - handoffAwayAt < HANDOFF_GRACE_MS

    private fun rememberRemoteIntent(playing: Boolean) {
        remoteIntentPlaying = playing
        remoteIntentAt = System.currentTimeMillis()
    }

    private fun remoteIntent(): Boolean? =
        if (System.currentTimeMillis() - remoteIntentAt < REMOTE_INTENT_MS) remoteIntentPlaying else null

    /**
     * No server state machine, no remote target: this phone just plays. The
     * cluster and the engine between them carry everything needed - the
     * track, the queue around it and where to come in - and publishing the
     * member state makes the server side follow instead of the other way
     * around.
     */
    private suspend fun toggleLocal() {
        log.i("toggle: engine source=${player.hasSource} " +
                "uri='${player.state.value.trackUri.takeLast(12)}' playing=${player.isPlaying}"
        )
        if (player.hasSource) {
            if (player.isPlaying) {
                log.i("toggle: pausing the engine here")
                player.pause()
                publishLocalFromEngine(playing = false)
            } else {
                val loadedUri = player.state.value.trackUri
                val loadedArtist = artistUriOf(loadedUri)
                if (loadedArtist.isNotBlank() && ArtistBanStore.banned(context, loadedArtist)) {
                    log.i("toggle: resume of '$loadedUri' blocked, artist '$loadedArtist' is banned")
                    player.stop()
                    return
                }
                log.i("toggle: resuming the engine here")
                player.resume()
                publishLocalFromEngine(playing = true)
            }
            return
        }
        val cluster = connect.cluster.value
        if (cluster == null) {
            log.w("toggle: no command and no cluster, nothing to play")
            return
        }
        val track = cluster.track
        if (track.uri.isBlank()) {
            log.w("toggle: the cluster has no track, nothing to play")
            return
        }
        val clusterArtist = track.artistUri.ifBlank { artistUriOf(track.uri) }
        if (clusterArtist.isNotBlank() && ArtistBanStore.banned(context, clusterArtist)) {
            log.i("toggle: '${track.uri}' blocked, artist '$clusterArtist' is banned")
            return
        }
        // The seekbar paints the snapshot's raw spot once it goes stale, and
        // a resume owes the listener exactly that: a session that died
        // offline leaves the server holding "playing at the seek", and
        // extrapolating that forward — or wrapping it to zero past the end —
        // restarts a track the screen still shows mid-flight.
        val at = presentedPositionOf(cluster)
        if (state.isPlaying && state.trackUri == track.uri) {
            log.i("toggle: the engine holds no source, pausing the stream at ${at}ms")
            pausePresented(cluster, at)
            return
        }
        log.i("toggle: starting '${track.title}' here at ${at}ms, this phone takes the stream")
        startLocal(track, cluster.contextUri, cluster.contextIndex, at, playing = true)
    }

    /**
     * Pauses what this device is presenting without an engine to pause: the
     * member state goes out stopped so the next press resumes from here
     * instead of restarting the track from its first second.
     */
    private suspend fun pausePresented(cluster: ClusterState, at: Long) {
        player.pause()
        progress.set(at, progress.durationMs)
        state = state.copy(isPlaying = false, isBuffering = false)
        connect.publishLocalState(
            track = cluster.track,
            contextUri = state.contextUri.takeIf { it.isNotBlank() } ?: cluster.contextUri,
            contextIndex = cluster.contextIndex,
            positionMs = at,
            playing = false,
            durationMs = cluster.track.durationMs.takeIf { it > 0L } ?: progress.durationMs,
            shuffle = state.shuffleMode != ShuffleMode.OFF,
            repeatContext = state.repeatMode == RepeatMode.REPEAT_ALL,
            repeatTrack = state.repeatMode == RepeatMode.REPEAT_ONE,
            enhancement = if (state.shuffleMode == ShuffleMode.SMART_SHUFFLE) ENHANCEMENT_SMART else "NONE",
            queueRevision = cluster.queueRevision,
            contextDescription = state.queueContextLabel
                .takeIf { it.isNotBlank() && state.queueContext == cluster.contextUri }
                .orEmpty(),
            nextRows = queueTailRows(cluster.contextUri),
            prevRows = queuePrevRows(),
        )
    }

    /**
     * Starts the engine on a track and claims the account's stream: the UI
     * moves first so the screen answers instantly, the engine follows and
     * the published member state makes every other client follow too.
     */
    private suspend fun startLocal(
        track: ClusterTrack,
        contextUri: String,
        contextIndex: Int,
        positionMs: Long,
        playing: Boolean,
        startEngine: Boolean = true,
    ) {
        var row = track
        if ((row.title.isBlank() || row.artistName.isBlank() || row.artistUri.isBlank()) &&
            (row.uri.startsWith("spotify:track:") || row.uri.startsWith("spotify:episode:"))
        ) {
            runSuspendCatching { TrackSource.decorate(context, listOf(row.uri))[row.uri] }.getOrNull()?.let { found ->
                row = row.copy(
                    title = found.title,
                    artistName = found.artists,
                    artistUri = found.artistUri,
                    imageUrl = found.imageUrl,
                    albumUri = found.albumUri,
                    albumTitle = found.album,
                    durationMs = if (found.durationMs > 0L) found.durationMs else row.durationMs,
                    explicit = found.explicit,
                )
                decorated[row.uri] = TrackItem(
                    title = found.title,
                    artist = found.artists,
                    uri = row.uri,
                    imageUrl = found.imageUrl.takeIf { it.isNotBlank() },
                    durationMs = found.durationMs,
                    isExplicit = found.explicit,
                    albumUri = found.albumUri,
                    albumName = found.album,
                    artistUri = found.artistUri,
                    artistUris = found.artistUris,
                    hasVideo = found.video,
                    isEnhanced = row.isEnhanced,
                )
            }
        }
        val duration = adoptDuration.takeIf { it > 0L }
            ?: row.durationMs.takeIf { it > 0L }
            ?: if (row.uri.startsWith("local:")) 0L else progress.durationMs
        val nextUris = decorated[row.uri]?.artistUris.orEmpty()
            .ifEmpty { state.artistUris.takeIf { state.trackUri == row.uri }.orEmpty() }
        state = state.copy(
            title = row.title,
            artist = row.artistName,
            coverUrl = row.imageUrl,
            trackUri = row.uri,
            artistUri = row.artistUri.ifBlank { state.artistUri.takeIf { state.trackUri == row.uri }.orEmpty() },
            artistUris = nextUris,
            artistNames = state.artistNames.takeIf { nextUris == state.artistUris }.orEmpty(),
            albumUri = row.albumUri.ifBlank { state.albumUri.takeIf { state.trackUri == row.uri }.orEmpty() },
            albumName = row.albumTitle.ifBlank { state.albumName.takeIf { state.trackUri == row.uri }.orEmpty() },
            explicit = row.explicit,
            isPlaying = playing,
            isBuffering = playing,
            contextUri = contextUri,
            controllingRemote = false,
            activeDeviceName = "Quackify",
            activeDeviceId = deviceId,
            connectedDevice = localOutputLabel(),
            isBluetoothOutput = isLocalBluetooth(),
            devices = state.devices.map { it.copy(active = it.id == deviceId) },
        )
        hydrateArtistCredits()
        progress.set(positionMs, duration)
        if (startEngine) {
            player.play(row.asCommandTrack(), connect.spclientHost, positionMs)
            if (!playing) player.pause()
        }
        connect.holdsStream = true
        if (!localQueueActive) publishLocalFromEngine(positionMs, playing)
        publishQueue(connect.cluster.value)
        loadChapters(row.uri)
        if (row.uri.startsWith("spotify:track:") || row.uri.startsWith("spotify:episode:")) {
            if (contextUri.isBlank() || contextUri == row.uri || contextUri.startsWith("spotify:search:")) primeStation(row.uri)
        }
    }

    /**
     * The engine moved to the queued track on its own: adopt it instead of
     * restarting. The bridge state moves first, the member PUT tells the
     * cluster, and the started report goes out once the pushed command names
     * the same track.
     */
    private suspend fun adoptEngineAdvance(uri: String) {
        gaplessQueuedUri = ""
        player.clearQueuedNext()
        if (localQueueActive) {
            adoptLocalAdvance(uri)
            return
        }
        val rows = chainFor()
        val at = rowOf(rows, uri)
        if (at >= 0) resumeRow = at + 1
        val server = connect.cluster.value
        val contextUri = chainContext.ifBlank { server?.contextUri.orEmpty() }
        val window = server?.window().orEmpty()
        val windowAt = window.indexOfFirst { it.uri == uri }
        var row = windowAt.takeIf { it >= 0 }?.let { window[it] }
        if (row == null) {
            val found = runSuspendCatching { TrackSource.decorate(this.context, listOf(uri))[uri] }.getOrNull()
            row = ClusterTrack(
                uri = uri,
                uid = TrackUid.get(uri),
                title = found?.title.orEmpty(),
                artistName = found?.artists.orEmpty(),
                artistUri = found?.artistUri.orEmpty(),
                imageUrl = found?.imageUrl.orEmpty(),
                albumTitle = "",
                albumUri = found?.albumUri.orEmpty(),
                durationMs = found?.durationMs ?: 0L,
                explicit = found?.explicit ?: false,
                creativeId = "",
            )
        }
        val index = when {
            windowAt >= 0 -> server?.indexOf(windowAt) ?: -1
            at >= 0 -> at
            else -> -1
        }
        log.i("gapless: adopting '${row.title.ifBlank { uri.takeLast(12) }}' ctxIdx=$index")
        adoptDuration = player.durationForItem(uri).takeIf { it > 0L } ?: 0L
        startLocal(row, contextUri, index, 0L, playing = true, startEngine = false)
        adoptDuration = 0L
        val deadline = SystemClock.elapsedRealtime() + 3000L
        while (connect.playback?.currentTrack?.uri != uri && SystemClock.elapsedRealtime() < deadline) {
            delay(100.milliseconds)
        }
        val command = connect.playback
        if (command?.currentTrack?.uri != uri) {
            log.w("gapless: the command never caught up with '${uri.takeLast(12)}', started report skipped")
            return
        }
        val duration = player.durationForItem(uri).takeIf { it > 0L }
            ?: player.durationMs.takeIf { it > 0L }
            ?: row.durationMs
        progress.set(0L, duration)
        publishLocalFromEngine(0L, true)
        val snapshot = Snapshot.of(
            command,
            DebugSource.STARTED_PLAYING,
            positionMs = 0L,
            previousPositionMs = 0L,
            speed = 1.0,
            durationMs = duration,
            format = player.format.takeIf { it > 0 }?.toString().orEmpty(),
            bitrate = player.bitrate,
            quality = player.quality,
            videoOn = canvasOn,
        )
        if (snapshot == null) {
            log.w("gapless: no snapshot for the adopted track")
            return
        }
        val accepted = connect.report(snapshot)
        command.currentTrack?.takeIf { !it.isAd }?.let { adopted ->
            connect.melody.playbackStart(adopted, snapshot.stateId, 0L)
            connect.melody.start(adopted, snapshot.stateId, 0L, paused = false)
            if (!adopted.isDirect) connect.melody.keysystem()
            connect.melody.audioParams(adopted, 0L)
        }
        log.i("report started_playing accepted=$accepted pos=0 (gapless) fmt=${snapshot.format}")
        queueGaplessNext(uri)
    }

    private fun loadChapters(uri: String) {
        if (!uri.startsWith("spotify:episode:")) {
            if (state.chapters.isNotEmpty()) state = state.copy(chapters = emptyList())
            return
        }
        if (state.chapters.isNotEmpty() && state.trackUri == uri) return
        state = state.copy(chapters = emptyList())
        scope.launch {
            val spans = runSuspendCatching { Podcasts.chapters(context, uri) }.getOrDefault(emptyList())
            if (spans.isEmpty() || player.state.value.trackUri != uri) return@launch
            state = state.copy(chapters = spans.map {
                ChapterMarker(title = it.title, startMs = it.startMs, endMs = it.endMs)
            })
        }
    }

    /**
     * Plays an ad-hoc track list — "Play all" on an artist page or the
     * What's New tab — as its own context. The search: URI keeps the chain
     * machinery honest (a made-up context would be overwritten the moment
     * any list rendered), and [label] rides along so the queue header names
     * what is actually playing instead of a search query nobody typed.
     */
    fun playCustomQueue(uris: List<String>, label: String) {
        val rows = uris.filter { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") }
            .distinct()
        if (rows.isEmpty()) return
        val context = Search.searchUriOf(label.ifBlank { "Play all" })
        screen = rows
        sessionQueue = emptyList()
        sessionQueueContext = ""
        shuffledContext = ""
        chainRows = rows
        chainContext = context
        resumeRow = 0
        rememberChain(context)
        state = state.copy(queueContext = context, queueContextLabel = label)
        publishQueue(connect.cluster.value)
        scope.launch {
            playTrack(rows.first(), context, 0)
        }
    }

    /**
     * Plays the landed local files through the main engine: the queue holds
     * the local rows alone and the server is left entirely out of it, while
     * the mini player, the now-playing view, the crossfade and the queue ride
     * the same machinery any other playback does. Returns false when the
     * tapped row would not open, so the screen can say so.
     */
    fun playLocalQueue(entries: List<LocalFileEntry>, startIndex: Int): Boolean {
        val tapped = entries.getOrNull(startIndex)
        if (tapped == null) return false
        TrackDownloads.load(context)
        if (!TrackDownloads.entryOpens(context, tapped)) {
            log.w("local queue refused: '${tapped.fileName}' no longer opens its source")
            return false
        }
        val playable = entries.filter { TrackDownloads.entryOpens(context, it) }
        val start = playable.indexOfFirst { it.uri == tapped.uri }
        if (start < 0) {
            log.w("local queue refused: the tapped row is the only thing that would not open")
            return false
        }
        localQueueActive = true
        localQueueRows = playable
        screen = emptyList()
        sessionQueue = emptyList()
        sessionQueueContext = ""
        shuffledContext = ""
        chainRows = playable.map { it.uri }
        chainContext = TrackDownloads.LOCAL_QUEUE_CONTEXT
        resumeRow = start
        playable.forEach { entry ->
            decorated[entry.uri] = TrackItem(
                title = entry.title,
                artist = entry.artist,
                uri = entry.uri,
                imageUrl = entry.imageUrl,
                durationMs = entry.durationMs,
            )
        }
        state = state.copy(
            queueContext = TrackDownloads.LOCAL_QUEUE_CONTEXT,
            queueContextLabel = context.getString(R.string.local_files),
        )
        publishLocalQueueView()
        log.i("local queue of ${playable.size} row(s) starts at row $start '${tapped.title}'")
        scope.launch { playLocalTrack(tapped, 0L) }
        return true
    }

    private suspend fun playLocalTrack(entry: LocalFileEntry, fromMs: Long): Boolean {
        val source = TrackDownloads.playableSource(context, entry)
        if (source == null) {
            log.w("local play of '${entry.fileName}' refused: its source no longer opens")
            return false
        }
        localQueueActive = true
        val row = clusterTrackFor(entry.uri)
        val index = rowOf(chainFor(), entry.uri)
        startLocal(row, TrackDownloads.LOCAL_QUEUE_CONTEXT, index, fromMs, playing = true, startEngine = false)
        publishLocalQueueView()
        val command = row.asCommandTrack().copy(
            directFiles = listOf(DirectFile(url = source.toString(), bitrate = 0, impressions = emptyList())),
        )
        player.playLocal(command, fromMs)
        return true
    }

    /**
     * The local queue's advance: repeat one replays the row, the walk picks
     * the next file that still opens, and repeat all wraps the list once.
     */
    private suspend fun advanceLocal(ended: String) {
        val rows = localQueueRows
        if (rows.isEmpty()) return
        val at = rowOf(rows.map { it.uri }, ended)
        if (at >= 0) resumeRow = at + 1
        if (state.repeatMode == RepeatMode.REPEAT_ONE && at >= 0) {
            log.i("local advance -> repeating '${rows[at].fileName}'")
            playLocalTrack(rows[at], 0L)
            return
        }
        var cursor = at + 1
        var wrapped = false
        while (true) {
            if (cursor >= rows.size) {
                if (state.repeatMode == RepeatMode.REPEAT_ALL && !wrapped && rows.isNotEmpty()) {
                    wrapped = true
                    cursor = 0
                    continue
                }
                log.i("local queue ran out after '${ended.takeLast(12)}', holding")
                return
            }
            val next = rows[cursor]
            resumeRow = cursor + 1
            if (playLocalTrack(next, 0L)) {
                log.i("local advance -> '${next.fileName}' at row $cursor")
                return
            }
            cursor++
        }
    }

    private suspend fun skipLocalQueue(forward: Boolean, force: Boolean) {
        val rows = localQueueRows
        if (rows.isEmpty()) return
        val at = rows.indexOfFirst { it.uri == state.trackUri }
        if (!forward) {
            if (!force && player.positionMs > RESTART_MS) {
                player.seekTo(0L)
                return
            }
            val back = when {
                at > 0 -> rows[at - 1]
                state.repeatMode == RepeatMode.REPEAT_ALL -> rows.lastOrNull()
                else -> null
            }
            if (back != null) {
                playLocalTrack(back, 0L)
            } else {
                player.seekTo(0L)
            }
            return
        }
        val next = rows.getOrNull(at + 1)
            ?: if (state.repeatMode == RepeatMode.REPEAT_ALL) rows.firstOrNull() else null
        if (next == null) {
            log.i("local skip at the end of the list, holding")
            return
        }
        if (!playLocalTrack(next, 0L)) advanceLocal(state.trackUri)
    }

    private fun queueGaplessNextLocal(currentUri: String) {
        if (!seamlessEnabled()) return
        if (sleepEndOfTrackArmed) {
            log.i("seamless: the sleep timer stops at this track, nothing pre-queued")
            return
        }
        if (videoActive()) return
        val rows = localQueueRows
        val at = rows.indexOfFirst { it.uri == currentUri }
        if (at < 0) return
        // advanceLocal replays the row under repeat one; pre-queue the row
        // itself so that ending is seamless instead of a restart.
        val next = if (state.repeatMode == RepeatMode.REPEAT_ONE) rows[at]
            else rows.getOrNull(at + 1) ?: return
        val source = TrackDownloads.playableSource(context, next) ?: run {
            log.i("seamless: '${next.fileName}' no longer opens, nothing pre-queued")
            return
        }
        val command = clusterTrackFor(next.uri).asCommandTrack().copy(
            directFiles = listOf(DirectFile(url = source.toString(), bitrate = 0, impressions = emptyList())),
        )
        if (player.queueNextLocal(command)) {
            gaplessQueuedUri = next.uri
            log.i("gapless: the local '${next.uri.takeLast(12)}' handed behind the current track")
        }
    }

    /**
     * The sheet's edit while the local files queue plays: the upcoming rows
     * reorder or drop inside the local chain alone, the server hears nothing.
     * [uris] is the arrangement the sheet left standing; rows it left out
     * were removed, rows it did not mention keep their place at the end.
     */
    private fun applyLocalQueueArrangement(uris: List<String>) {
        if (uris.isEmpty()) return
        val anchor = player.state.value.trackUri.ifBlank { state.trackUri }
        val rows = localQueueRows
        if (rows.isEmpty()) return
        val at = rows.indexOfFirst { it.uri == anchor }
        if (at < 0) {
            log.w("local queue arrangement ignored: '${anchor.takeLast(12)}' is not in the list")
            return
        }
        val head = rows.take(at + 1)
        val tail = rows.drop(at + 1)
        val byUri = tail.associateBy { it.uri }
        val shown = uris.filter { byUri.containsKey(it) }.distinct()
        val arranged = shown.mapNotNull { byUri[it] } + tail.filterNot { it.uri in shown }
        localQueueRows = head + arranged
        chainRows = localQueueRows.map { it.uri }
        resumeRow = head.size
        // A row pre-queued for gapless may no longer sit behind the current
        // one; re-prime the preload so the seamless hand-over follows the
        // new order instead of jumping to the row that used to be next.
        if (gaplessQueuedUri.isNotBlank() && gaplessQueuedUri != arranged.firstOrNull()?.uri) {
            player.clearQueuedNext()
            gaplessQueuedUri = ""
            queueGaplessNextLocal(anchor)
        }
        publishLocalQueueView()
        reportQueueEdit(if (arranged.size == tail.size) QueueEditKind.REORDER else QueueEditKind.REMOVE)
        log.i("local queue arranged: ${arranged.size} of ${tail.size} row(s) behind row $at")
    }

    /**
     * The engine moved to a pre-queued local file on its own: adopt the row
     * into the state and the queue view without asking the server anything.
     */
    private suspend fun adoptLocalAdvance(uri: String) {
        gaplessQueuedUri = ""
        player.clearQueuedNext()
        val at = localQueueRows.indexOfFirst { it.uri == uri }
        if (at >= 0) resumeRow = at + 1
        adoptDuration = player.durationForItem(uri).takeIf { it > 0L } ?: 0L
        startLocal(clusterTrackFor(uri), TrackDownloads.LOCAL_QUEUE_CONTEXT, at, 0L, playing = true, startEngine = false)
        adoptDuration = 0L
        publishLocalQueueView()
    }

    /**
     * The queue view while the local list plays: the rows behind the current
     * file as "next from Local files", nothing queued, no server echo.
     */
    private fun publishLocalQueueView() {
        val anchor = player.state.value.trackUri.ifBlank { state.trackUri }
        val chain = chainFor()
        val at = rowOf(chain, anchor)
        val upcoming = chain.drop(at + 1).map { uri -> rowItem(uri) }
        val previousRow = if (at > 0) rowItem(chain[at - 1]) else null
        state = state.copy(
            queue = emptyList(),
            queueFromContext = upcoming,
            queueContext = TrackDownloads.LOCAL_QUEUE_CONTEXT,
            queueContextLabel = context.getString(R.string.local_files),
            previousTrack = previousRow,
            nextTrack = upcoming.firstOrNull(),
        )
        log.i("local queue ${upcoming.size} row(s) behind '${anchor.takeLast(12)}'")
    }

    private fun onLocalPlayerEvent(event: PlayerEvent) {
        when (event) {
            is PlayerEvent.Started -> {
                streamFailedUri = ""
                if (event.uri.isNotBlank() && event.uri == player.queuedNextUri) {
                    log.i("gapless: the engine moved to '${event.uri.takeLast(12)}' on its own")
                    scope.launch { adoptLocalAdvance(event.uri) }
                    return
                }
                scope.launch { queueGaplessNextLocal(event.uri.ifBlank { state.trackUri }) }
            }
            is PlayerEvent.Ended -> {
                val ended = event.uri.ifBlank { player.state.value.trackUri }
                if (seamlessEnabled() && player.currentUri != ended) return
                scope.launch { advanceLocal(ended) }
            }
            is PlayerEvent.Failed -> {
                log.w("local player failed: ${event.message}")
                presentStreamFailure(null)
            }
            else -> Unit
        }
    }

    private fun primeStation(seed: String) {
        if (seed.isBlank()) return
        if (chainContext == primedStationFor && chainRows.isNotEmpty()) return
        if (primedStationFor == seed && primeJob?.isActive == true) return
        if (chainContext.isNotBlank() && !chainContext.startsWith("spotify:search:") && chainRows.isNotEmpty()) return
        primedStationFor = seed
        primeJob?.cancel()
        primeJob = scope.launch {
            val station = runSuspendCatching { Krespot.artists.artistRadio(context, seed) }.getOrNull()
            if (station.isNullOrBlank()) return@launch
            val rows = runSuspendCatching { Krespot.collections.collection(context, station, hydrateSaved = false) }.getOrNull()
                ?.tracks
                ?.map { it.uri }
                ?.filter { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") }
                .orEmpty()
            if (rows.isEmpty()) return@launch
            if (chainContext.isNotBlank() && !chainContext.startsWith("spotify:search:") && chainContext != station) return@launch
            if (player.state.value.trackUri != seed) return@launch
            val played = autoplayPlayedUris() - seed
            // Nothing fresh to prime with: the station rotates by recency,
            // the rows heard longest ago leading, so a long listening
            // history does not replay the same rows in the same order.
            val heard = autoplayHeard()
            val usable = rows.filterNot { it in played }
                .ifEmpty { rows.sortedByDescending { heard.indexOf(it) } }
            val isSearch = chainContext.startsWith("spotify:search:")
            val allRows = if (isSearch && seed !in usable) listOf(seed) + usable else usable
            val start = allRows.indexOfFirst { it != seed }.coerceAtLeast(0)
            chainRows = allRows
            if (!isSearch) {
                chainContext = station
            }
            resumeRow = start
            log.i("station '$station' primed from '${seed.takeLast(12)}', " +
                    "${allRows.size} rows at row $start (search=$isSearch)"
            )
            publishQueue(connect.cluster.value)
        }
    }

    /** The cluster row for what the engine plays, thin when nothing knows it yet. */
    private fun localTrackRow(): ClusterTrack? {
        val uri = player.state.value.trackUri.takeIf { it.isNotBlank() } ?: return null
        connect.cluster.value?.window()?.firstOrNull { it.uri == uri }?.let { return it }
        return clusterTrackFor(uri)
    }

    private fun clusterTrackFor(uri: String): ClusterTrack {
        val shown = decorated[uri]
        val sameShown = state.trackUri == uri
        // The provider has to survive the local rebuild: the member PUT
        // serialises it back to the cluster, and a queue row or a smart
        // shuffle recommendation that goes out as plain "context" loses its
        // badge (and its queue placement) on the next cluster read.
        val smartLive = smartOn(connect.cluster.value)
        // A uri seated both as a queued row and as its context copy must not
        // rebuild the context row from the queued copy: the member PUT would
        // re-seat the row as provider "queue", and a queue clear could then
        // never settle because its own publish keeps the row queued.
        val seated = connect.cluster.value?.window()?.filter { it.uri == uri }
        val provider = (seated?.firstOrNull { it.provider != "queue" }?.provider
            ?: seated?.firstOrNull()?.provider).orEmpty()
            .takeIf { smartLive || it != "enhanced_recommendation" }.orEmpty()
            .ifBlank { if (smartLive && enhancedCached(uri)) "enhanced_recommendation" else "" }
        return ClusterTrack(
            uri = uri,
            uid = TrackUid.get(uri),
            title = shown?.title?.takeIf { it.isNotBlank() }
                ?: state.title.takeIf { it.isNotBlank() && sameShown }.orEmpty(),
            artistName = shown?.artist?.takeIf { it.isNotBlank() }
                ?: state.artist.takeIf { it.isNotBlank() && sameShown }.orEmpty(),
            artistUri = shown?.artistUri?.takeIf { it.isNotBlank() }
                ?: state.artistUri.takeIf { sameShown }.orEmpty(),
            imageUrl = shown?.imageUrl?.takeIf { it.isNotBlank() }
                ?: state.coverUrl.takeIf { sameShown }.orEmpty(),
            albumTitle = "",
            albumUri = shown?.albumUri?.takeIf { it.isNotBlank() }.orEmpty(),
            durationMs = shown?.durationMs?.takeIf { it > 0L }
                ?: if (uri.startsWith("local:")) 0L else progress.durationMs.takeIf { it > 0L } ?: 0L,
            explicit = shown?.isExplicit ?: false,
            creativeId = "",
            provider = provider,
        )
    }

    /** Publishes the engine's current state as this phone's player state. */
    private suspend fun publishLocalFromEngine(positionMs: Long = -1L, playing: Boolean? = null) {
        val track = localTrackRow() ?: return
        val at = connect.cluster.value
        val uri = track.uri
        val index = at?.takeIf { it.track.uri == uri }?.contextIndex
            ?: rowOf(chainFor(), uri).takeIf { it >= 0 }
            ?: at?.window()?.indexOfFirst { it.uri == uri }?.takeIf { it >= 0 }?.let { at.indexOf(it) }
            ?: 0
        val contextUri = state.contextUri.takeIf { it.isNotBlank() }
            ?: chainContext.takeIf { it.isNotBlank() }
            ?: at?.contextUri.orEmpty()
        val nextRows = queueTailRows(contextUri, uri)
        // The machine's revision is its own: a live cluster read shows a
        // 20-digit server counter, while the hash below is a UInt this app
        // kept mirroring into the cluster's queue_revision on every publish -
        // and every set_queue then read that fake value back and sent it as
        // the command's revision, one the machine never issued. The web player
        // only ever echoes the machine's revision through, so the commands
        // here read it from the freshest cluster instead of inventing one.
        val queueRevision = at?.queueRevision.orEmpty()
        connect.publishLocalState(
            track = track,
            contextUri = contextUri,
            contextIndex = index,
            positionMs = if (positionMs >= 0L) positionMs else player.positionMs,
            playing = playing ?: player.isPlaying,
            durationMs = player.durationMs.takeIf { it > 0L } ?: track.durationMs,
            shuffle = state.shuffleMode != ShuffleMode.OFF,
            repeatContext = state.repeatMode == RepeatMode.REPEAT_ALL,
            repeatTrack = state.repeatMode == RepeatMode.REPEAT_ONE,
            enhancement = if (state.shuffleMode == ShuffleMode.SMART_SHUFFLE) ENHANCEMENT_SMART else "NONE",
            queueRevision = queueRevision,
            contextDescription = state.queueContextLabel
                .takeIf { it.isNotBlank() && state.queueContext == contextUri }
                .orEmpty(),
            nextRows = nextRows,
            prevRows = queuePrevRows(),
        )
        refreshVideoFlags()
    }

    /**
     * The rows this shuffle session already played, in play order: what the
     * cluster's prev_tracks should carry so other clients show the real
     * history instead of the linear context. The wire order is the one the
     * cluster parser (and librespot, and every other publish path here)
     * expects — oldest first, with the most recently played row last — so
     * the history round-trips back into the same chronological window
     * instead of a reversed one.
     */
    private fun queuePrevRows(): List<ClusterTrack> {
        if (state.shuffleMode == ShuffleMode.OFF) return emptyList()
        val history = synchronized(shuffleOrderLock) { playedInShuffle.toList() }
        val current = state.trackUri
        return history
            .filter { it.isNotBlank() && it != current }
            .distinct()
            .takeLast(PREV_HISTORY_MAX)
            .map { clusterTrackFor(it) }
    }

    private fun queueTailRows(contextUri: String, currentUri: String = state.trackUri): List<ClusterTrack> {
        val at = connect.cluster.value
        val follows = at != null && sameList(at.contextUri, contextUri)
        // The smart session's recommendations leave with the session: once
        // the mode reads off, rebranding them as plain context rows would
        // reseat them on the server, and the read-back would then paint them
        // back into "Next from" as rows nothing owns anymore. They drop
        // instead, the way the official queue behaves when the lens goes.
        // A lagging echo of this phone's own earlier publish - the responses
        // land seconds late right after a skip, a pause or a replay - still
        // names the row the engine has already moved past, and echoing that
        // window would reseat the previous session's order on the server.
        // While this device is the player, its chain is the arrangement to
        // publish instead.
        val echoLagsEngine = player.hasSource && at != null && at.track.uri.isNotBlank() &&
                at.track.uri != currentUri &&
                (at.activeDeviceId.isBlank() || at.activeDeviceId == deviceId)
        val serverRows = if (follows && !echoLagsEngine) {
            if (smartOn(at)) at.fromContext else at.fromContext.filterNot { it.isEnhanced }
        } else {
            emptyList()
        }
        val enhanced = enhancedQueue(contextUri)
        if (enhanced.isNotEmpty()) {
            val kept = at?.window().orEmpty()
            val rows = enhancedUpcoming(contextUri, currentUri)
                .filter { it.uri != currentUri }
                .distinctBy { it.uri }
                .take(ENHANCED_TAIL_MAX)
            return rows.map { row ->
                kept.firstOrNull { it.uri == row.uri }?.takeIf { it.title.isNotBlank() }
                    ?: clusterTrackFor(row.uri).copy(provider = if (row.enhanced) "enhanced_recommendation" else "")
            }
        }
        val queued = queuedTail.filterNot { it.uri == currentUri }.map { row ->
            val known = at?.queued?.firstOrNull { it.uri == row.uri }
                ?: at?.window()?.firstOrNull { it.uri == row.uri && it.isQueued }
            known ?: asQueued(clusterTrackFor(row.uri))
        }
        // The arranged chain this device actually follows (the full context
        // fetched for the screen, minus what already played): while this
        // phone is the player it is the only place the "Next from" rows
        // live, so the member PUT must carry them or every other client
        // in the account sees an empty queue behind the current track.
        val queuedUris = buildSet { queued.forEach { row -> add(row.uri) } }
        val chainTail = chainFor()
            .drop(rowOf(chainFor(), currentUri).coerceAtLeast(-1) + 1)
            .filterNot { it in queuedUris }
            .distinct()
            .take(PUBLISH_TAIL_MAX)
        val context = when {
            // The locally arranged order (shuffled, restored, or reduced by a
            // swipe) is authoritative while this device is the player: the
            // server window only echoes what the last member PUT said, and a
            // stale one would resurrect rows the user just removed.
            pendingQueueOrder.isNotEmpty() ->
                pendingContextRows.asSequence()
                    .map { it.uri }
                    .filterNot { it == currentUri || it in queuedUris }
                    .take(QUEUE_VIEW_MAX)
                    .map { uri -> clusterTrackFor(uri) }
                    .toList()
            sameList(sessionQueueContext, contextUri) && sessionQueue.isNotEmpty() ->
                sessionQueue.asSequence().filterNot { it == currentUri || it in queuedUris }.take(QUEUE_VIEW_MAX).map { uri -> clusterTrackFor(uri) }.toList()
            follows && serverRows.isNotEmpty() -> {
                // A fresh play restarted this very context while the machine's
                // window still described the old cursor. With realtime sync
                // off the echo below would re-seat the previous session's
                // tail verbatim (the queue sheet kept showing D,E,F for a
                // replay that starts at A), so the restart re-seeds the
                // window from the chain captured for exactly this play -
                // the arrangement this device actually follows - once the
                // play settles.
                if (contextRestartPending && !pendingActive() &&
                    chainTail.isNotEmpty() && sameList(chainContext, contextUri)
                ) {
                    contextRestartPending = false
                    chainTail.map { uri -> clusterTrackFor(uri) }
                } else if (realtimeSyncEnabled()) {
                    val atWindow = serverRows.indexOfFirst { it.uri == currentUri }
                    when {
                        atWindow >= 0 -> serverRows.drop(atWindow + 1)
                            .filterNot { row -> queued.any { it.uri == row.uri } }
                        // A fresh play restarted this very context while the
                        // machine's window still described the old cursor: the
                        // new anchor is not in it, and echoing that window
                        // verbatim re-seated the tail of the previous session
                        // (the queue sheet showed D,E,F for a replay that
                        // starts at A). The chain, captured from the screen
                        // for exactly this play, is the arrangement this
                        // device actually follows.
                        chainTail.isNotEmpty() && sameList(chainContext, contextUri) ->
                            chainTail.map { uri -> clusterTrackFor(uri) }
                        else -> serverRows
                            .filterNot { row -> queued.any { it.uri == row.uri } }
                    }
                } else {
                    // The echo was computed for the track before this one: rows
                    // the chain already sits past belong behind the playing
                    // row, and keeping them left the queue a step behind the
                    // song that actually plays whenever a skip or a queue tap
                    // moved the row inside the same context.
                    val chain = chainFor()
                    val at = rowOf(chain, currentUri)
                    val ahead = if (at > 0 && sameList(chainContext, contextUri)) {
                        serverRows.filterNot { row -> chain.indexOf(row.uri) in 0 until at }
                    } else {
                        serverRows
                    }
                    ahead.filterNot { row -> queued.any { it.uri == row.uri } }
                }
            }
            chainTail.isNotEmpty() ->
                chainTail.map { uri -> clusterTrackFor(uri) }
            follows ->
                serverRows.filterNot { row -> queued.any { it.uri == row.uri } }
            else -> emptyList()
        }
        return queued + context
    }

    private fun asQueued(track: ClusterTrack): ClusterTrack {
        val metadata = runSuspendCatching { JSONObject(track.raw) }.getOrElse { JSONObject() }
        metadata.put("is_queued", "true")
        return track.copy(provider = "queue", queued = true, raw = metadata.toString())
    }

    /** Parks where a failing track froze so the next start of it - a toggle,
     * a skip echo, a re-entry from the server - resumes there instead of
     * restarting from zero. Cleared by the next track change like the engine
     * does for its own resume store. */
    private fun parkResumeAt(uri: String, positionMs: Long) {
        if (uri.isBlank() || positionMs <= 0L) return
        resumeUri = uri
        resumeAt = positionMs
        log.i("resume parked at ${positionMs}ms for '${uri.takeLast(12)}'")
    }

    private fun resumePositionFor(uri: String): Long? {
        if (uri.isBlank() || uri != resumeUri) return null
        val at = resumeAt
        resumeUri = ""
        resumeAt = 0L
        return at.takeIf { it > 0L }
    }

    /** The spot the screen shows for the cluster: the live extrapolation
     *  only while the snapshot is fresh and playing, the snapshot's own
     *  position once either goes stale — the same rule the mirror paints
     *  by, so a resume lands where the seekbar says it is. */
    private fun presentedPositionOf(cluster: ClusterState): Long {
        val fresh = cluster.stateAtMs > 0L &&
                System.currentTimeMillis() - cluster.stateAtMs <= LIVE_STATE_MS
        return if (cluster.isPlaying && fresh) cluster.positionNow() else cluster.positionMs
    }

    /**
     * A stream failure freezes the whole presentation on one coherent
     * identity: the engine's own item is the cut that died - the mirror
     * now names it in the player state - so the screen, the parked resume
     * pair, the play session and the member state all say the same track,
     * not the previous one the deferred repaint left standing. The resume
     * pair is planted from that same uri with the engine's frozen spot, so
     * a replay answers the track the screen shows at the place it froze.
     */
    private fun presentStreamFailure(command: PlaybackCommand?): String {
        val failedUri = if (videoActive()) state.trackUri
        else player.state.value.trackUri.ifBlank { state.trackUri }
        val failedAt = player.positionMs
        streamFailedUri = failedUri
        endPlaySession(failedUri, "trackerror")
        parkResumeAt(failedUri, failedAt)
        if (failedUri != state.trackUri) {
            val known = command?.currentTrack?.takeIf { it.uri == failedUri }
                ?: held?.takeIf { it.uri == failedUri }
            if (known != null) {
                held = null
                state = state.copy(
                    title = known.name,
                    artist = known.artists,
                    coverUrl = known.imageUrl,
                    trackUri = failedUri,
                    albumName = known.album,
                    explicit = known.explicit,
                    isPlaying = false,
                    isBuffering = false,
                )
                progress.set(failedAt, known.durationMs.takeIf { it > 0L } ?: progress.durationMs)
            } else {
                val candidate = decorated[failedUri] ?: queuedTail.firstOrNull { it.uri == failedUri }
                state = state.copy(
                    title = candidate?.title.orEmpty(),
                    artist = candidate?.artist.orEmpty(),
                    coverUrl = candidate?.imageUrl.orEmpty(),
                    trackUri = failedUri,
                    albumName = candidate?.albumName.orEmpty(),
                    explicit = candidate?.isExplicit ?: false,
                    isPlaying = false,
                    isBuffering = false,
                )
                if (candidate == null || candidate.imageUrl.isNullOrBlank()) scheduleDecorate(listOf(failedUri))
                progress.set(failedAt, progress.durationMs)
            }
        } else {
            state = state.copy(isPlaying = false, isBuffering = false)
        }
        scope.launch {
            runSuspendCatching {
                publishLocalFromEngine(
                    positionMs = failedAt,
                    playing = false,
                )
            }
        }
        return failedUri
    }

    private suspend fun skipTo(next: Boolean, force: Boolean = false) {
        val cluster = connect.cluster.value
        val active = cluster?.activeDevice
        val remote = active != null && active.id != deviceId
        if (remote) {
            val what = if (next) "next" else "previous"
            log.i("skip $what on the remote device '${active.name}'")
            if (connect.skipOn(active.id, next)) {
                delay(SKIP_SETTLE_MS.milliseconds)
                settleSkip(active.id)
                return
            }
            log.w("skip: '${active.name}' refused the $what, leaving the stream where it is")
            return
        }
        if (!force && state.trackUri.startsWith("spotify:episode:") && state.chapters.isNotEmpty()) {
            if (skipChapter(next)) return
        }
        skipLocal(forward = next, force = force)
    }

    private fun skipChapter(forward: Boolean): Boolean {
        val chapters = state.chapters
        if (chapters.isEmpty()) return false
        val pos = player.positionMs.takeIf { it > 0L } ?: progress.positionMs
        if (forward) {
            val nextChapter = chapters.firstOrNull { it.startMs > pos + 1000L }
            if (nextChapter != null) {
                log.i("skip: jumping to next podcast chapter '${nextChapter.title}' at ${nextChapter.startMs}ms")
                listener.onSeek(nextChapter.startMs)
                return true
            }
            return false
        } else {
            val currentChapter = chapters.lastOrNull { pos >= it.startMs } ?: return false
            if (pos - currentChapter.startMs > 3000L) {
                log.i("skip: restarting current podcast chapter '${currentChapter.title}' at ${currentChapter.startMs}ms")
                listener.onSeek(currentChapter.startMs)
                return true
            }
            val prevChapter = chapters.lastOrNull { it.startMs < currentChapter.startMs }
            if (prevChapter != null) {
                log.i("skip: jumping to previous podcast chapter '${prevChapter.title}' at ${prevChapter.startMs}ms")
                listener.onSeek(prevChapter.startMs)
                return true
            }
            return false
        }
    }

    private fun applyReplaceState(command: PlaybackCommand) {
        if (localQueueActive) {
            log.i("push ignored: the local files queue is playing, the server keeps its own state")
            return
        }
        val track = command.currentTrack ?: run {
            if (command.isTransfer) {
                log.i("transfer pushed with no machine, taking the stream from the cluster")
                scope.launch {
                    connect.refreshCluster()
                    takeBackHere()
                }
            } else {
                log.w("replace_state: it names no track")
            }
            return
        }
        log.i("replace_state: '${track.name}' idx=${command.stateIndex} " +
                "paused=${command.paused} sm=${command.stateMachineId.take(10)}"
        )
        connect.learn(command)
        TrackUid.learn(command)
        val loaded = player.state.value.trackUri
        val moved = command.seekToMs >= 0L
        val position = if (moved) command.seekToMs else progress.positionMs
        val nextArtistUri = if (track.uri != state.trackUri) artistUriOf(track.uri) else state.artistUri
        val nextAlbumUri = if (track.uri != state.trackUri) albumUriOf(track.uri) else state.albumUri
        val nextAlbumName = if (track.uri != state.trackUri) albumNameOf(track.uri) else state.albumName
        val nextUris = if (track.uri != state.trackUri) {
            (decorated[track.uri]?.artistUris).orEmpty().ifEmpty {
                state.artistUris.takeIf { state.artistUri == nextArtistUri && it.isNotEmpty() }.orEmpty()
            }
        } else {
            state.artistUris
        }
        state = state.copy(
            title = track.name,
            artist = track.artists,
            coverUrl = track.imageUrl,
            trackUri = track.uri,
            artistUri = nextArtistUri,
            artistUris = nextUris,
            artistNames = state.artistNames.takeIf { nextUris == state.artistUris }.orEmpty(),
            albumUri = nextAlbumUri,
            albumName = track.album.ifBlank { nextAlbumName },
            isPlaying = if (loaded == track.uri && player.hasSource) player.isPlaying
            else !command.paused,
            isBuffering = if (loaded == track.uri && player.hasSource) state.isBuffering else false,
            controllingRemote = false,
            activeDeviceName = "Quackify",
            activeDeviceId = deviceId,
            connectedDevice = localOutputLabel(),
            isBluetoothOutput = isLocalBluetooth(),
            devices = state.devices.map { it.copy(active = it.id == deviceId) },
        )
        hydrateArtistCredits()
        progress.set(position, progress.durationMs)
        val from = command.startAtMs
        if (loaded == track.uri) {
            val at = if (moved) from else player.positionMs
            log.i("replace_state: the engine already holds it, following paused=${command.paused} " +
                    "seek_to=${command.seekToMs} at ${at}ms"
            )
            if (moved) player.seekTo(from)
            if (command.paused) {
                player.pause()
            } else {
                player.resume()
                if (moved) player.seekTo(from)
            }
            return
        }
        log.i("replace_state: loading '${track.name}' from ${from}ms paused=${command.paused} " +
                "seek_to=${command.seekToMs}"
        )
        pendingReasonEnd = "fwdbtn"
        pendingReasonStart = "fwdbtn"
        player.play(track, connect.spclientHost, from)
        if (command.paused) player.pause()
    }

    private fun applyControl(command: PlaybackCommand) {
        val what = command.endpoint
        log.i("control '$what' from the server, applying it here")
        when (what) {
            "pause" -> {
                if (player.hasSource && player.isPlaying) player.pause()
                state = state.copy(isPlaying = false, isBuffering = false)
            }
            "resume" -> {
                if (player.hasSource && !player.isPlaying) player.resume()
                state = state.copy(isPlaying = true, isBuffering = false)
            }
            "skip_next" -> scope.launch { skipLocal(forward = true) }
            "skip_prev" -> scope.launch { skipLocal(forward = false) }
            "skip_to" -> {
                connect.learn(command)
                TrackUid.learn(command)
                val track = command.currentTrack
                if (track == null || track.uri.isBlank()) {
                    log.w("control skip_to carries no machine row, nothing to move to")
                    return
                }
                if (remoteTarget().isNotBlank()) return
                if (player.hasSource && player.state.value.trackUri == track.uri) return
                pendingReasonEnd = "fwdbtn"
                pendingReasonStart = "fwdbtn"
                scope.launch {
                    player.prefetch(track.uri, connect.spclientHost)
                    player.play(track, connect.spclientHost, command.startAtMs)
                }
            }
            "seek_to" -> {
                val at = command.startAtMs
                scope.launch { player.seekTo(at) }
            }
            else -> log.w("control '$what' is not handled here yet")
        }
    }

    private suspend fun skipLocal(forward: Boolean, force: Boolean = false) {
        if (!forward) {
            previous(force)
            return
        }
        pendingReasonEnd = "fwdbtn"
        pendingReasonStart = "fwdbtn"
        if (localQueueActive) {
            skipLocalQueue(forward = true, force = force)
            return
        }
        val cluster = connect.cluster.value ?: run {
            log.w("skip: no cluster to move through")
            return
        }
        val here = playingUri(cluster)
        if (forward) {
            val queuedUris = queuedTail.map { it.uri } + cluster.queued.map { it.uri }
            val queuedIdx = queuedUris.indexOfFirst { it != here && !bannedTrack(it).also { banned ->
                if (banned) log.i("skip: bypassing banned queued '${it.takeLast(12)}'")
            } }
            if (queuedIdx >= 0) {
                val queuedUri = queuedUris[queuedIdx]
                log.i("skip next to the queued '${queuedUri.takeLast(12)}' of " +
                    "${queuedTail.size + cluster.queued.size} queued"
                )
                queuedTail = queuedTail.drop((queuedIdx + 1).coerceAtMost(queuedTail.size))
                playTrack(queuedUri, chainContext.ifBlank { cluster.contextUri }, -1)
                return
            }
            val upcoming = enhancedUpcoming(chainContext.ifBlank { cluster.contextUri }, here)
            val pick = upcoming.map { it.uri }.firstOrNull { it != here && !bannedTrack(it).also { banned ->
                if (banned) log.i("skip: bypassing banned upcoming '${it.takeLast(12)}'")
            } }
            if (!pick.isNullOrBlank() && pick != here) {
                log.i("skip next from the enhanced queue: '${pick.takeLast(12)}' " +
                    "of ${upcoming.size} upcoming"
                )
                playTrack(pick, chainContext.ifBlank { cluster.contextUri }, -1)
                return
            }
        }
        if (sameList(sessionQueueContext, chainContext.ifBlank { cluster.contextUri }) && sessionQueue.isNotEmpty()) {
            if (sessionQueue.firstOrNull() == here) sessionQueue = sessionQueue.drop(1)
            var pick: String? = null
            while (sessionQueue.isNotEmpty()) {
                val candidate = sessionQueue.first()
                if (candidate == here) {
                    sessionQueue = sessionQueue.drop(1)
                    continue
                }
                if (bannedTrack(candidate)) {
                    log.i("skip: bypassing banned play-order '${candidate.takeLast(12)}'")
                    sessionQueue = sessionQueue.drop(1)
                    continue
                }
                pick = candidate
                break
            }
            if (pick != null) {
                log.i("skip next from the play order: '${pick.takeLast(12)}' of ${sessionQueue.size} ahead")
                playTrack(pick, chainContext.ifBlank { cluster.contextUri }, -1)
                return
            }
        }
        if (forward && sessionQueue.isEmpty() && shuffleOwnsOrder(cluster) && !here.startsWith(AD_PREFIX)) {
            finishShuffleOrder(here, chainContext.ifBlank { cluster.contextUri }, cluster)
            return
        }
        // The flat arrangement a queue edit left standing outranks the
        // chain walk below: a dragged row skips where it was dragged to,
        // spent as it hands rows over so the walk takes over once it runs
        // dry.
        if (forward && rearrangedUris.isNotEmpty()) {
            val dragged = rearrangedUris.firstOrNull { it != here && !bannedTrack(it).also { banned ->
                if (banned) log.i("skip: bypassing banned arranged '${it.takeLast(12)}'")
            } }
            if (dragged != null) {
                rearrangedUris = rearrangedUris.filterNot { it == dragged }
                log.i("skip next -> '${dragged.takeLast(12)}' where the sheet put it, " +
                        "${rearrangedUris.size} still standing"
                )
                playTrack(dragged, chainContext.ifBlank { cluster.contextUri }, -1)
                return
            }
            rearrangedUris = emptyList()
        }
        val chain = if (realtimeSyncEnabled() && cluster.nextTracks.isNotEmpty()) emptyList() else chainFor()
        val chainAt = rowOf(chain, here)
        if (chainAt >= 0 && chainAt + 1 < chain.size) {
            var row = chainAt + 1
            while (row < chain.size && bannedTrack(chain[row]).also { banned ->
                if (banned) log.i("skip: bypassing banned chain row $row '${chain[row].takeLast(12)}'")
            }) {
                row++
            }
            if (row < chain.size) {
                log.i("skip next from the chain: row $row of ${chain.size} '${chain[row].takeLast(12)}'")
                resumeRow = row
                playTrack(chain[row], chainContext, row)
                return
            }
        }
        val window = cluster.window()
        val at = window.indexOfFirst { it.uri == here }
        if (at < 0) {
            log.w("skip: '${here.takeLast(12)}' is not in the cluster window")
            return
        }
        val step = if (forward) 1 else -1
        var cursor = at + step
        while (cursor in window.indices && (!window[cursor].isVisible || untitled(window[cursor]) || bannedRow(window[cursor]))) cursor += step
        if (cursor !in window.indices) {
            if (repeatContextOn(cluster)) {
                cursor = if (forward) {
                    window.indexOfFirst { it.isVisible }
                } else {
                    window.indexOfLast { it.isVisible }
                }
            }
            if (cursor !in window.indices) {
                log.w("skip: there is no ${if (forward) "next" else "previous"} row to move to")
                // Nothing stands behind this track — no queued row, no play
                // order, no chain, nothing in the window. With autoplay on
                // the next press still owes the listener a track, so it
                // seeds from here instead of leaving the button dead.
                if (forward && !here.startsWith(AD_PREFIX)) {
                    autoplayFrom(here)
                }
                return
            }
        }
        if (forward && !realtimeSyncEnabled() && shuffleOn(cluster) && !smartOn(cluster)) {
            val order = shuffleTail(cluster.contextUri, window.filter { it.isVisible }.map { it.uri }, here)
            val pick = order.firstOrNull { uri ->
                val row = window.firstOrNull { it.uri == uri }
                uri != here && row != null && row.isVisible && !untitled(row) && !bannedRow(row)
            }
            val picked = if (pick == null) -1 else window.indexOfFirst { it.uri == pick }
            if (picked >= 0) cursor = picked
        }
        val row = window[cursor]
        val index = if (row.isQueued) -1 else cluster.indexOf(cursor)
        log.i("skip ${if (forward) "next" else "previous"} here: '${row.title}' idx=$index")
        markPending(row.uri, index, cluster.contextUri)
        val machineRow = connect.playback != null && row.uid.isNotBlank()
        val skipped = if (machineRow) {
            val ok = connect.skipToRow("", row.uri, row.uid)
            if (ok) pullMachineAfterCommand() else log.w("skip_to '${row.uri.takeLast(12)}' refused, falling back to play")
            ok
        } else {
            false
        }
        if (!skipped && connect.playback != null && connect.play(cluster.contextUri, row.uri, row.uid, index)) {
            state = state.copy(
                title = row.title,
                artist = row.artistName,
                coverUrl = row.imageUrl,
                trackUri = row.uri,
                artistUri = row.artistUri,
                albumUri = row.albumUri,
            )
            progress.set(0L, progress.durationMs)
            return
        }
        log.i("skip: the server has no say here, starting '${row.title}' on this phone")
        startLocal(row, cluster.contextUri, index, 0L, playing = true)
        clearPending()
    }

    /**
     * The user picked this phone in "Listening on": take the stream back
     * without asking the server for permission - becoming the active member
     * is what transfer means for the device that ends up with the audio.
     */
    private suspend fun takeBackHere() {
        handoffAwayAt = 0L
        val at = connect.cluster.value
        val track = at?.track
        if (at == null || track == null || track.uri.isBlank()) {
            if (player.hasSource) {
                log.i("back home: nothing to take over, claiming the engine's stream")
                connect.holdsStream = true
                publishLocalFromEngine()
                state = state.copy(
                    controllingRemote = false,
                    activeDeviceName = "Quackify",
                    activeDeviceId = deviceId,
                    connectedDevice = localOutputLabel(),
                    isBluetoothOutput = isLocalBluetooth(),
                    devices = state.devices.map { it.copy(active = it.id == deviceId) }
                )
            } else {
                log.w("back home: nothing to take over yet")
            }
            return
        }
        val old = at.activeDevice?.takeIf { it.id != deviceId }
        if (old != null && at.isPlaying) {
            log.i("back home: pausing '${old.name}' before the move")
            connect.setPausedOn(old.id, playing = true)
            rememberRemoteIntent(false)
        }
        if (old != null) {
            log.i("back home: transferring the stream from '${old.name}'")
            connect.transferTo(deviceId, settle = false)
        }
        if (player.hasSource && player.state.value.trackUri == track.uri) {
            log.i("back home: the engine already holds '${track.title}', claiming the stream")
            connect.holdsStream = true
            val where = at.positionNow()
            val playing = at.isPlaying
            if (kotlin.math.abs(player.positionMs - where) > RESYNC_MS) player.seekTo(where)
            if (playing && !player.isPlaying) player.resume()
            if (!playing && player.isPlaying) player.pause()
            publishLocalFromEngine(where, playing)
            state = state.copy(
                controllingRemote = false,
                activeDeviceName = "Quackify",
                activeDeviceId = deviceId,
                connectedDevice = localOutputLabel(),
                isBluetoothOutput = isLocalBluetooth(),
                devices = state.devices.map { it.copy(active = it.id == deviceId) }
            )
            return
        }
        log.i("back home: taking the stream at ${at.positionNow()}ms of '${track.title}' " +
                "paused=${!at.isPlaying}"
        )
        startLocal(track, at.contextUri, at.contextIndex, at.positionNow(), playing = at.isPlaying)
    }

    private suspend fun settleSkip(remoteId: String) {
        val before = state.trackUri
        repeat(SKIP_TRIES) { attempt ->
            connect.refreshCluster()
            val at = connect.cluster.value
            if (at != null && at.track.uri != before && at.activeDevice?.id == remoteId) {
                log.i("skip landed on '${at.track.uri.takeLast(12)}' at attempt ${attempt + 1}")
                hydrateCurrent(at)
                return
            }
            delay(SKIP_RETRY_MS.milliseconds)
        }
        log.w("skip: the cluster still names '${state.trackUri.takeLast(12)}' after $SKIP_TRIES reads")
    }

    /**
     * Waits for the remote device to name the track we asked it to play. The
     * server answers 202 even when the target drops the command, so the only
     * reliable signal is the cluster moving to the requested row.
     */
    private suspend fun awaitRemoteTrack(uri: String, remoteId: String): Boolean {
        repeat(PLAY_LAND_TRIES) { attempt ->
            delay((if (attempt == 0) SKIP_SETTLE_MS else SKIP_RETRY_MS).milliseconds)
            val at = connect.cluster.value
            if (at != null && at.track.uri == uri && at.activeDevice?.id == remoteId) {
                log.i("play '$uri' landed on the remote at attempt ${attempt + 1}")
                return true
            }
            connect.refreshCluster()
            val after = connect.cluster.value
            if (after != null && after.track.uri == uri && after.activeDevice?.id == remoteId) {
                log.i("play '$uri' landed on the remote after refresh ${attempt + 1}")
                return true
            }
        }
        return false
    }

    private suspend fun previous(force: Boolean = false) {
        pendingReasonEnd = "backbtn"
        pendingReasonStart = "backbtn"
        val loaded = player.positionMs
        if (!force && player.hasSource && loaded > RESTART_MS) {
            log.i("previous: at ${loaded}ms, restarting the track instead")
            player.seekTo(0L)
            return
        }
        if (localQueueActive) {
            skipLocalQueue(forward = false, force = force)
            return
        }
        val current = state.trackUri
        val shuffled = connect.cluster.value?.let { shuffleOn(it) } == true
        if (shuffled) {
            var back: String? = null
            synchronized(shuffleOrderLock) {
                while (playedInShuffle.isNotEmpty()) {
                    val last = playedInShuffle.removeLast()
                    if (last != current) {
                        back = last
                        break
                    }
                }
            }
            val pick = back
            if (!pick.isNullOrBlank()) {
                log.i("previous: '${pick.takeLast(12)}' from the shuffle history")
                resumeRow = -1
                playTrack(pick, chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() }, -1)
                return
            }
        }
        val rows = chainFor()
        val at = rowOf(rows, current)
        val row = if (at > 0) rows[at - 1] else null
        if (row != null) {
            log.i("previous: row ${at - 1} of ${rows.size} from '${current.takeLast(12)}'")
            resumeRow = at - 1
            playTrack(row, chainContext, at - 1)
            return
        }
        val cluster = connect.cluster.value
        if (cluster == null) {
            log.w("previous: nothing to go back to")
            return
        }
        val window = cluster.window()
        val anchor = cluster.anchorOf(current)
        var back = anchor - 1
        while (back >= 0 && !window[back].isVisible) back--
        val track = window.getOrNull(back)
        if (track == null) {
            log.w("previous: '${current.takeLast(12)}' is at the start of the window")
            return
        }
        log.i("previous: window $back ctxIdx=${cluster.indexOf(back)} '${track.title}'")
        resumeRow = -1
        playTrack(track.uri, cluster.contextUri, cluster.indexOf(back))
    }

    private suspend fun bannedTrack(uri: String): Boolean {
        val artist = artistUriOf(uri)
        return artist.isNotBlank() && ArtistBanStore.banned(context, artist)
    }

    private fun bannedCachedUri(uri: String): Boolean {
        if (ArtistBanStore.snapshot().isEmpty()) return false
        val artist = artistUriOf(uri)
        return artist.isNotBlank() && ArtistBanStore.bannedCached(artist)
    }

    private fun bannedRow(track: ClusterTrack): Boolean {
        val artist = track.artistUri.ifBlank { artistUriOf(track.uri) }
        val banned = artist.isNotBlank() && ArtistBanStore.bannedCached(artist)
        if (banned) log.i("skip: bypassing banned window row '${track.uri.takeLast(12)}'")
        return banned
    }

    private fun bannedAheadTrack(track: ClusterTrack): Boolean {
        val artist = track.artistUri.ifBlank { artistUriOf(track.uri) }
        val banned = artist.isNotBlank() && ArtistBanStore.bannedCached(artist)
        if (banned) log.i("prefetch: skipping banned lookahead '${track.uri.takeLast(12)}'")
        return banned
    }

    private suspend fun playTrack(uri: String, contextUri: String, hint: Int) {
        if (pendingReasonEnd.isBlank()) {
            pendingReasonEnd = "endplay"
            pendingReasonStart = "click"
        }
        if ((contextUri.isBlank() || contextUri == uri) && isContainerUri(uri)) {
            val first = runSuspendCatching { rowsOf(uri).firstOrNull() }.getOrNull()
            if (!first.isNullOrBlank() && first != uri) {
                log.i("playTrack '$uri' is a container, starting at '${first.takeLast(12)}'")
                captureChain(uri)
                playTrack(first, uri, 0)
                return
            }
        }
        val banCandidates = buildList {
            if (contextUri.startsWith("spotify:artist:")) add(contextUri)
            artistUriOf(uri).takeIf { it.isNotBlank() }?.let(::add)
        }.distinct()
        val bannedArtist = banCandidates.firstOrNull { ArtistBanStore.banned(context, it) }
        if (bannedArtist != null) {
            log.i("playTrack '$uri' blocked, artist '$bannedArtist' is banned")
            return
        }
        noteShufflePlay(uri)
        val cluster = connect.cluster.value
        if (cluster != null && contextUri.isNotBlank()) {
            val window = cluster.window()
            val at = window.indexOfFirst { it.uri == uri }
            if (at >= 0 && contextUri == cluster.contextUri) {
                val track = window[at]
                val index = cluster.indexOf(at)
                log.i("playTrack '$uri' from window[$at] ctxIdx=$index")
                playConfirmed(cluster.contextUri, uri, track.uid, index, sameMachine = true)
                return
            }
        }
        val fallback = contextUri.ifBlank { if (uri.startsWith("spotify:")) uri else "spotify:track:$uri" }
        val enhanced = if (fallback.startsWith("spotify:track:")) enhancedQueue(chainContext) else emptyList()
        val at = enhanced.indexOfFirst { it.uri == uri }
        val context = if (at >= 0 && chainContext.isNotBlank()) chainContext else fallback
        val single = context.startsWith("spotify:track:") || context.startsWith("spotify:episode:")
        val known = if (chainContext == context) chainRows.indexOfFirst { it == uri } else -1
        val index = when {
            single -> -1
            at >= 0 -> at
            known >= 0 -> known
            hint >= 0 -> hint
            else -> -1
        }
        val uid = TrackUid.get(uri)
        log.i("playTrack '$uri' outside the cluster window, '$context' ctxIdx=$index " +
                "chain=$known hint=$hint uid=${uid.take(12).ifBlank { "none" }}"
        )
        playConfirmed(context, uri, uid, index)
    }

    private fun remoteTarget(): String {
        val active = connect.cluster.value?.activeDevice ?: return ""
        return if (active.id != deviceId) active.id else ""
    }

    /** Queue edits belong to the machine that owns the slot: the active
     * device while another one plays, this device otherwise. */
    private fun queueCommandTarget(): String = remoteTarget().ifBlank { deviceId }

    private suspend fun playConfirmed(
        context: String,
        uri: String,
        uid: String,
        index: Int,
        sameMachine: Boolean = false,
    ) {
        if (localQueueActive) {
            localQueueActive = false
            localQueueRows = emptyList()
            log.i("a catalogue play takes the engine back from the local files queue")
        }
        if (uri.startsWith("spotify:track:") || uri.startsWith("spotify:episode:")) {
            player.prefetch(uri, connect.spclientHost)
        }
        sendSmartTap(uri, uid)
        rearmSmart(chainContext.ifBlank { context })
        val enhancedNow = enhancedQueue(context).any { it.uri == uri && it.enhanced }
        val smartNow = connect.cluster.value?.let { smartOn(it) } == true
        if (smartNow) {
            // Every row this session played, playlist track or recommendation,
            // so the cursor never offers the same row twice.
            synchronized(shuffleOrderLock) { playedSmart.add(uri) }
        }
        if (state.isEnhanced != enhancedNow) state = state.copy(isEnhanced = enhancedNow)
        val remote = remoteTarget()
        if (remote.isNotBlank()) {
            markPending(uri, index, context)
            if (sameMachine && uid.isNotBlank()) {
                if (connect.skipToRow(remote, uri, uid) && awaitRemoteTrack(uri, remote)) return
                connect.refreshCluster(force = true)
                val fresh = connect.cluster.value?.window()?.firstOrNull { it.uri == uri }?.uid.orEmpty()
                if (fresh.isNotBlank() && fresh != uid) {
                    log.w("play '$uri': skip_to never landed, retrying on a fresh machine read")
                    markPending(uri, index, context)
                    if (connect.skipToRow(remote, uri, fresh) && awaitRemoteTrack(uri, remote)) return
                }
                log.w("play '$uri': the remote kept its machine, rebuilding it with play")
            }
            if (connect.play(context, uri, uid, index, targetDeviceId = remote)) {
                if (awaitRemoteTrack(uri, remote)) return
                if (uid.isNotBlank()) {
                    log.w("play '$uri': the remote ignored the uid from another machine, retrying without it")
                    markPending(uri, index, context)
                    if (connect.play(context, uri, "", index, targetDeviceId = remote) &&
                        awaitRemoteTrack(uri, remote)
                    ) {
                        return
                    }
                }
                clearPending()
                log.w("play '$uri': the remote never started it, dropping the wait")
            } else {
                clearPending()
                log.w("playFromCluster: the server refused '${uri.takeLast(12)}', dropping the wait")
            }
            return
        }
        if (connect.playback == null) {
            startLocalConfirmed(context, uri, index)
            return
        }
        markPending(uri, index, context)
        val machineRow = sameMachine && uid.isNotBlank()
        val skipped = if (machineRow) {
            val ok = connect.skipToRow("", uri, uid)
            if (ok) {
                pullMachineAfterCommand()
            } else {
                log.w("skip_to '${uri.takeLast(12)}' refused, falling back to play")
            }
            ok
        } else {
            false
        }
        if (!skipped && !connect.play(context, uri, uid, index, targetDeviceId = "")) {
            clearPending()
            startLocalConfirmed(context, uri, index)
            return
        }
        val confirmed = awaitTrack(uri, context, CONFIRM_MS)
        if (confirmed && correctRow(context, uri, index)) return
        connect.refreshCluster()
        val live = connect.playback
        if (live != null && live.isAd) {
            log.i("play '$uri': an ad break is in the way, the track follows it")
            return
        }
        val settled = connect.cluster.value ?: run {
            clearPending()
            return
        }
        if (settled.track.uri == uri) {
            log.i("play '$uri': the cluster already names it at ctxIdx=${settled.contextIndex}")
            if (remoteTarget().isNotBlank()) {
                log.i("play '$uri': another device is playing it, this one stays quiet")
                return
            }
            val engine = player.state.value.trackUri
            if (!player.hasSource || engine != uri) {
                log.i("play '$uri': no push came, starting the engine from the cluster")
                player.play(settled.track.asCommandTrack(), connect.spclientHost, 0L)
            }
            return
        }
        val picked = live?.currentTrack?.uri.orEmpty()
        val at = settled.window().indexOfFirst { it.uri == uri }
        if (at < 0) {
            log.w("play '$uri': the cluster still describes '${settled.contextUri.take(32)}', " +
                    "not the context we asked for; retrying in '${context.take(32)}' at idx=$index"
            )
            if (connect.play(context, uri, uid, index, targetDeviceId = remoteTarget())) {
                awaitTrack(uri, context, CONFIRM_MS)
            } else {
                clearPending()
                startLocalConfirmed(context, uri, index)
            }
            return
        }
        log.w("play '$uri': the server picked '$picked' instead, retrying at ctxIdx=${settled.indexOf(at)}")
        markPending(uri, settled.indexOf(at), settled.contextUri)
        connect.play(
            settled.contextUri,
            uri,
            settled.window()[at].uid,
            settled.indexOf(at),
            targetDeviceId = remoteTarget(),
        )
    }

    /** Starts a row on this phone when the server cannot be asked to do it. */
    private suspend fun startLocalConfirmed(context: String, uri: String, index: Int) {
        val cluster = connect.cluster.value
        val row = cluster?.window()?.firstOrNull { it.uri == uri && it.isVisible }
            ?: cluster?.takeIf { it.track.uri == uri }?.track
            ?: clusterTrackFor(uri)
        val resume = resumePositionFor(uri) ?: 0L
        log.i("play '$uri': starting it here at ${resume}ms ctxIdx=$index ctx='${context.takeLast(24)}'")
        startLocal(row, context, index, resume, playing = true)
        clearPending()
    }

    private suspend fun correctRow(context: String, uri: String, index: Int): Boolean {
        val started = connect.playback?.currentTrack ?: return true
        if (started.uri == uri) return true
        if (started.contextUri != context) return true
        if (uri == context) return true
        var learned = TrackUid.get(uri)
        if (learned.isBlank()) {
            connect.refreshCluster()
            learned = TrackUid.get(uri)
        }
        if (learned.isBlank()) {
            log.w("play '$uri': the server started '${started.name}' and the uid of the row we wanted " +
                    "is still unknown, leaving it"
            )
            return true
        }
        log.i("play '$uri': the server started '${started.name}', asking again with the uid it just " +
                "taught us (${learned.take(12)}) at idx=$index"
        )
        markPending(uri, index, context)
        if (!connect.play(context, uri, learned, index, targetDeviceId = remoteTarget())) {
            clearPending()
            return true
        }
        return awaitTrack(uri, context, CONFIRM_MS)
    }

    private suspend fun awaitTrack(uri: String, context: String, millis: Long): Boolean {
        fun settled(): Boolean {
            val track = connect.playback?.currentTrack ?: return false
            if (track.uri == uri) return true
            // An episode is one specific thing the user tapped: no other row
            // in the same show may settle for it. Elsewhere the context is a
            // real confirmation because the row is a member of a whole the
            // server may re-order.
            if (uri.startsWith("spotify:episode:")) return false
            return context.isNotBlank() && track.contextUri == context
        }
        val until = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < until) {
            if (settled()) return true
            delay(120L.milliseconds)
        }
        return settled()
    }

    private fun flushHeld() {
        val track = held ?: return
        held = null
        log.w("held '${track.name}' never reached the engine, showing it anyway")
        val duration = track.durationMs.takeIf { it > 0L } ?: progress.durationMs
        state = state.copy(
            title = track.name,
            artist = track.artists,
            coverUrl = track.imageUrl,
            trackUri = track.uri,
            albumName = track.album,
            explicit = track.explicit,
            isPlaying = false,
            isBuffering = false,
        )
        progress.set(0L, duration)
    }

    private suspend fun settleCluster(uri: String, index: Int) {
        repeat(CLUSTER_TRIES) { attempt ->
            if (attempt > 0) delay(CLUSTER_RETRY_MS.milliseconds)
            if (!connect.refreshCluster()) return
            val at = connect.cluster.value ?: return
            if (at.track.uri != uri) {
                log.w("cluster: the server names '${at.track.title}' instead of '$uri'")
                return
            }
            if (index <= 0 || at.contextIndex != 0) return
            log.w("cluster: idx=${at.contextIndex} but the row asked for $index, trying again")
        }
    }

    private suspend fun seekRemote(positionMs: Long) {
        val cluster = connect.cluster.value ?: return
        val active = cluster.activeDevice ?: return
        if (active.id == deviceId) return
        if (cluster.disallowSeeking) {
            log.w("seek $positionMs ignored, the cluster disallows seeking")
            return
        }
        val duration = cluster.durationMs.takeIf { it > 0L } ?: progress.durationMs
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs
        log.i("seek $positionMs -> ${target}ms on '${active.name}'")
        progress.set(target, duration)
        if (!connect.seekOn(active.id, target)) {
            log.w("seek: '${active.name}' refused it")
            return
        }
        delay(SKIP_SETTLE_MS.milliseconds)
        connect.refreshCluster()
    }

    private fun pauseRemoteOnExit() {
        val active = connect.cluster.value?.activeDevice ?: return
        if (active.id == deviceId) {
            log.i("leaving, this device holds the stream, nothing to hand over")
            return
        }
        if (!state.isPlaying) {
            log.i("leaving, '${active.name}' is already paused")
            return
        }
        log.i("leaving, pausing '${active.name}'")
        scope.launch(NonCancellable + Dispatchers.Main.immediate) {
            runSuspendCatching {
                withTimeoutOrNull(2_000L.milliseconds) { connect.setPausedOn(active.id, playing = true) }
            }.onFailure { log.w("pause on exit failed ${it.javaClass.simpleName}") }
        }
        state = state.copy(isPlaying = false, isBuffering = false)
    }

    private fun advanceRemote() {
        if (!state.controllingRemote || !state.isPlaying) return
        if (player.hasSource) return
        val duration = progress.durationMs
        if (duration <= 0L) return
        val snapshot = cluster
        if (snapshot != null && !snapshot.isPlaying) return
        val next = snapshot?.positionNow() ?: (progress.positionMs + REMOTE_TICK_MS)
        val clamped = next.coerceIn(0L, duration)
        if (clamped == progress.positionMs) return
        progress.set(clamped, duration)
    }

    /**
     * Settings "Autoplay on startup": the first track the cluster names after
     * the app opens starts playing here right away — exactly what pressing
     * play on the loaded track does. It never steals the stream another
     * device is holding, skips ads, and only waits a short window before
     * giving up so a late cluster never surprises anyone.
     */
    private fun maybeAutoplayStartup(cluster: ClusterState) {
        if (!autoplayPending) return
        autoplayPending = false
        if (!autoplayOnStartup) return
        if (SystemClock.elapsedRealtime() - autoplayArmedAt > AUTOPLAY_WINDOW_MS) {
            log.i("autoplay: the session track came too late, staying quiet")
            return
        }
        if (cluster.track.uri.startsWith(AD_PREFIX)) return
        if (player.hasSource) return
        val remote = remoteTarget()
        if (remote.isNotBlank()) {
            log.i("autoplay: '${remote.take(12)}' owns the stream, not taking it")
            return
        }
        log.i("autoplay: the loaded track is here, starting playback")
        scope.launch { toggleLocal() }
    }

    private fun hydrateCurrent(cluster: ClusterState) {
        val uri = cluster.track.uri
        if (uri.isBlank() || uri in hydrateTried) return
        // Cluster metadata names one artist_uri per track, so a multi-artist
        // credit needs the decorate answer to know every credited uri. Keep
        // hydrating while the list is missing even when the cluster already
        // knows the title; single-artist tracks stop here as before.
        val creditsKnown = (decorated[uri]?.artistUris).orEmpty().isNotEmpty()
        val hydrateForCredits = cluster.track.artistName.contains(", ") && !creditsKnown
        if (cluster.track.title.isNotBlank() && cluster.track.artistName.isNotBlank() && !hydrateForCredits) return
        if (uri.startsWith(AD_PREFIX)) {
            hydrateTried += uri
            log.i("hydrate: an ad is playing, it carries no title")
            state = state.copy(
                title = "Advertisement",
                artist = "",
                trackUri = uri,
                isPlaying = if (player.hasSource) player.isPlaying else cluster.isPlaying,
                isBuffering = false,
            )
            progress.set(cluster.positionMs, cluster.durationMs)
            return
        }
        hydrateTried += uri
        scope.launch {
            val row = runSuspendCatching { TrackSource.decorate(context, listOf(uri))[uri] }.getOrNull()
            if (row == null) {
                hydrateTried -= uri
                log.w("hydrate: nothing came back for '${uri.takeLast(12)}', will retry")
                return@launch
            }
            val at = connect.cluster.value ?: return@launch
            if (at.track.uri != uri) return@launch
            log.i("hydrate: '${uri.takeLast(12)}' is '${row.title}' by '${row.artists}'")
            decorated[uri] = TrackItem(
                title = row.title,
                artist = row.artists,
                uri = uri,
                imageUrl = row.imageUrl.takeIf { it.isNotBlank() },
                durationMs = row.durationMs,
                isExplicit = row.explicit,
                albumUri = row.albumUri,
                albumName = row.album,
                artistUri = row.artistUri,
                artistUris = row.artistUris,
                hasVideo = row.video,
            )
            state = state.copy(
                title = row.title.ifBlank { state.title },
                artist = row.artists.ifBlank { state.artist },
                coverUrl = row.imageUrl.ifBlank { state.coverUrl },
                trackUri = uri,
                artistUri = row.artistUri.ifBlank { state.artistUri.takeIf { state.trackUri == uri }.orEmpty() },
                artistUris = row.artistUris.ifEmpty { state.artistUris.takeIf { state.trackUri == uri }.orEmpty() },
                albumUri = row.albumUri.ifBlank { state.albumUri.takeIf { state.trackUri == uri }.orEmpty() },
                albumName = row.album.ifBlank { state.albumName.takeIf { state.trackUri == uri }.orEmpty() },
            )
            refreshVideoFlags()
        }
    }

    private fun artistUriOf(uri: String): String = artistUriOf(uri, uriSources())

    private fun artistUrisOf(uri: String): List<String> = artistUrisOf(uri, uriSources())

    private fun albumUriOf(uri: String): String = albumUriOf(uri, uriSources())

    private fun albumNameOf(uri: String): String = albumNameOf(uri, uriSources())

    private fun uriSources(): UriSources = UriSources(
        cluster = cluster,
        decorated = decorated,
        queue = state.queue,
        queueFromContext = state.queueFromContext,
    )

    /**
     * The cluster and the state machine name one artist uri at most, so a
     * multi-artist track keeps a single-artist state and the picker never
     * opens. The track credits modal lists every credited artist; its Artist
     * group fills the missing uris and the exact names into the state.
     */
    private fun hydrateArtistCredits() {
        val uri = state.trackUri
        if (!uri.startsWith("spotify:track:")) return
        if (state.artistUris.count { it.startsWith("spotify:artist:") } > 1) return
        if (!state.artist.contains(",")) return
        if (uri in creditsTried) return
        creditsTried += uri
        scope.launch {
            val credits = runSuspendCatching { Krespot.albums.credits(context, uri) }.getOrNull()
            if (credits == null) {
                creditsTried -= uri
                return@launch
            }
            val main = credits.groups.firstOrNull { it.name == "Artist" }?.people.orEmpty()
                .filter { it.uri.startsWith("spotify:artist:") }
                .distinctBy { it.uri }
            if (main.size < 2) return@launch
            if (state.trackUri != uri) return@launch
            log.i("credits: '${uri.takeLast(12)}' carries ${main.size} main artist(s), the picker can open")
            state = state.copy(
                artistUris = main.map { it.uri },
                artistNames = main.map { it.name },
            )
        }
    }

    private fun mirror(cluster: ClusterState?) {
        if (cluster == null) return
        watchForIncomingTransfer(cluster)
        if (cluster.track.uri.isBlank()) {
            blankSeen = ""
            this.cluster = cluster
            publishDevices(cluster)
            publishQueue(cluster)
            return
        }
        maybeAutoplayStartup(cluster)
        restoreChain(cluster)
        if (cluster.track.title.isBlank() && cluster.track.artistName.isBlank()) {
            if (blankSeen != BLANK) {
                blankSeen = BLANK
                log.i("the cluster names '${cluster.track.uri.takeLast(12)}' with no metadata, " +
                        "keeping the track block as it is")
            }
            hydrateCurrent(cluster)
            this.cluster = cluster
            publishDevices(cluster)
            publishQueue(cluster)
            val remoteNow = cluster.activeDevice?.let { it.id != deviceId } == true
            if (!remoteNow && player.hasSource) {
                state = state.copy(isPlaying = player.isPlaying, isBuffering = false)
            }
            if (remoteNow) {
                // The server often names the next track before this device's
                // engine has left the current one (it advanced on our own
                // finalized report). Following that here would repaint the
                // screen with the next track's identity while its audio is
                // still the old one, so the block only moves once the engine
                // agrees or nothing is playing locally.
                val engineHolds = player.hasSource && player.state.value.trackUri.isNotBlank()
                val changed = cluster.track.uri != state.trackUri &&
                        (!engineHolds || cluster.track.uri == player.state.value.trackUri)
                if (changed) {
                    val duration = cluster.durationMs.takeIf { it > 0L } ?: progress.durationMs
                    val intent = remoteIntent()
                    val effPlaying = intent ?: cluster.isPlaying
                    val live = when {
                        intent != null && intent != cluster.isPlaying -> progress.positionMs
                        intent == false -> cluster.positionMs
                        else -> cluster.positionNow()
                    }
                    val resync = changed || state.isPlaying != effPlaying ||
                            kotlin.math.abs(live - progress.positionMs) > RESYNC_MS
                    val position = if (resync) live else progress.positionMs
                    state = state.copy(
                        title = "",
                        artist = "",
                        coverUrl = "",
                        trackUri = cluster.track.uri,
                        // A different track is starting: its credits are not
                        // the old one's, and the cluster row knows only one
                        // uri. Clear the list here; the decorate answer (from
                        // hydrateCurrent or the queue pass) refills it.
                        artistUri = "",
                        artistUris = (decorated[cluster.track.uri]?.artistUris).orEmpty(),
                        isPlaying = effPlaying,
                    )
                    progress.set(position, duration)
                } else {
                    val intent = remoteIntent()
                    state = state.copy(isPlaying = intent ?: cluster.isPlaying)
                }
            }
            return
        }
        blankSeen = ""
        this.cluster = cluster
        publishDevices(cluster)
        hydrateCurrent(cluster)
        TrackUid.learn(cluster)
        if (cluster.activeDevice?.id != deviceId) {
            log.v("prefetch skipped, another device owns the stream")
        } else {
            player.prefetchAhead(
                cluster.nextTracks.filter { !bannedAheadTrack(it) }.take(KEY_LOOKAHEAD),
                connect.spclientHost,
                cluster.track.uri
            )
            prefetchBehind(cluster.contextUri, cluster.track.uri)
        }
        if (cluster.activeDeviceId.isNotBlank() && cluster.activeDeviceId != activeSeen) {
            activeSeen = cluster.activeDeviceId
            log.i("the account's active device is " +
                    if (cluster.activeDeviceId == deviceId) "this one" else cluster.activeDeviceId.take(12)
            )
        }
        if (chainRows.isEmpty() && chainContext.isBlank() &&
            cluster.contextUri.isNotBlank() && cluster.nextTracks.isNotEmpty()
        ) {
            chainRows = cluster.window().filter { it.isVisible }.map { it.uri }
            chainContext = cluster.contextUri
            rememberChain(chainContext)
            log.i("chain from the cluster: ${chainRows.size} rows in " +
                    "'${chainContext.take(32)}' at '${cluster.track.uri.takeLast(12)}' " +
                    "queued=${cluster.queued.size}"
            )
        }
        val loaded = player.state.value.trackUri
        val stale = player.hasSource && loaded.isNotBlank() && cluster.track.uri != loaded
        val signature = "${cluster.track.uri}|${cluster.isPlaying}|${cluster.contextIndex}|" +
                "${cluster.nextTracks.size}|${cluster.prevTracks.size}|${cluster.contextUri}|" +
                "${cluster.track.title}|$stale"
        val moved = signature != clusterSeen
        if (moved) {
            clusterSeen = signature
            if (stale) {
                log.w("queue kept: the cluster names '${cluster.track.uri.takeLast(12)}' at " +
                        "idx=${cluster.contextIndex}, the engine has '${loaded.takeLast(12)}'"
                )
            }
            log.i("cluster ${cluster.updateReason} '${cluster.track.title}' by " +
                    "'${cluster.track.artistName}' playing=${cluster.isPlaying} " +
                    "pos=${cluster.positionMs}/${cluster.durationMs} " +
                    "ctxIdx=${cluster.contextIndex} next=${cluster.nextTracks.size} " +
                    "prev=${cluster.prevTracks.size} uid=${cluster.track.uid.take(12)}"
            )
        }
        publishQueue(cluster)
        publishModes()
        if (moved) {
            if (sessionQueue.firstOrNull() == cluster.track.uri) sessionQueue = sessionQueue.drop(1)
            if (!sameList(cluster.contextUri, shuffledContext) && shuffleOn(cluster) && !smartOn(cluster)) {
                scope.launch { applyShuffleOrder(true, cluster.contextUri) }
            }
        }
        val clusterArtist = cluster.track.artistUri
        if (cluster.track.uri == state.trackUri && clusterArtist.isNotBlank() && state.artistUri != clusterArtist) {
            state = state.copy(artistUri = clusterArtist)
        }
        val remoteActive = cluster.activeDevice?.let { it.id != deviceId } == true
        val nothingActive = cluster.activeDeviceId.isBlank() && cluster.activeDevice == null &&
                !player.hasSource
        val following = remoteActive || nothingActive
        if (connect.playback != null && !following) return
        if (remoteActive) hydrateCurrent(cluster)
        if (!following && player.hasSource) return
        val local = player.hasSource && !following
        val intent = remoteIntent()
        val fresh = cluster.stateAtMs > 0L &&
                System.currentTimeMillis() - cluster.stateAtMs <= LIVE_STATE_MS
        val followPlaying = if (nothingActive) {
            cluster.isPlaying && fresh
        } else {
            cluster.isPlaying
        }
        val position = when {
            local -> progress.positionMs
            intent != null && intent != cluster.isPlaying -> progress.positionMs
            followPlaying -> cluster.positionNow()
            else -> cluster.positionMs
        }
        val duration = cluster.durationMs.takeIf { it > 0L } ?: cluster.track.durationMs
        val sameTrack = cluster.track.uri == state.trackUri
        val nextUris = if (sameTrack) state.artistUris else artistUrisOf(cluster.track.uri)
        state = state.copy(
            title = cluster.track.title.ifBlank { if (sameTrack) state.title else "" },
            artist = cluster.track.artistName
                .ifBlank { decorated[cluster.track.uri]?.artist.orEmpty() }
                .ifBlank { if (sameTrack) state.artist else "" },
            coverUrl = cluster.track.imageUrl
                .ifBlank { decorated[cluster.track.uri]?.imageUrl.orEmpty() }
                .ifBlank { if (sameTrack) state.coverUrl else "" },
            trackUri = cluster.track.uri,
            artistUri = cluster.track.artistUri
                .ifBlank { if (sameTrack) state.artistUri else "" }
                .ifBlank { artistUriOf(cluster.track.uri) },
            // One cluster row names one artist_uri, not the whole credit
            // list; adopt the decorated (or queued) list when it exists and
            // otherwise drop the previous track's credits so they never leak
            // across track changes. hydrateCurrent and the credits hydrate
            // refill the list in the background.
            artistUris = nextUris,
            artistNames = state.artistNames.takeIf { nextUris == state.artistUris }.orEmpty(),
            albumUri = cluster.track.albumUri
                .ifBlank { if (sameTrack) state.albumUri else "" }
                .ifBlank { albumUriOf(cluster.track.uri) },
            albumName = cluster.track.albumTitle
                .ifBlank { decorated[cluster.track.uri]?.albumName.orEmpty() }
                .ifBlank { if (sameTrack) state.albumName else "" },
            isPlaying = if (local) player.isPlaying else (intent ?: followPlaying),
            isBuffering = if (local) player.state.value.buffering else false,
            explicit = if (sameTrack) state.explicit else cluster.track.explicit,
            contextUri = cluster.contextUri,
            contextLabel = contextLabelOf(cluster),
        )
        hydrateArtistCredits()
        progress.set(position, duration)
        watchForVanishedActive(cluster)
        refreshVideoFlags()
    }

    private fun contextLabelOf(cluster: ClusterState): String {
        if (cluster.fromContext.isNotEmpty() && cluster.fromContext.all { it.isAutoplay }) return ""
        return cluster.contextDescription.trim()
    }

    /** Consecutive cluster reads that no longer name the device that held the stream. */
    @Volatile
    private var goneReads = 0

    /** The context+track the last takeover was fired for, to avoid repeats. */
    @Volatile
    private var takeOverTried = ""

    /**
     * Watches for the device that held the stream dropping out of the
     * cluster: once it is gone from the device list and nothing became
     * active in its place, this phone brings the session home instead of
     * leaving "Listening on" without a current device. A single blank read
     * is not enough - the server briefly unsets the active device while a
     * remote re-publishes its state - so it takes two in a row, and the
     * device has to really be missing, not just idle.
     */
    private fun watchForVanishedActive(cluster: ClusterState) {
        val holder = activeSeen
        val gone = holder.isNotBlank() &&
                cluster.activeDeviceId.isBlank() &&
                cluster.devices.isNotEmpty() &&
                cluster.devices.none { it.id == holder }
        if (!gone || player.hasSource || pendingActive()) {
            goneReads = 0
            return
        }
        val track = cluster.track
        if (track.uri.isBlank() || track.isAd) {
            goneReads = 0
            return
        }
        goneReads++
        if (goneReads < GONE_READS) return
        goneReads = 0
        val stamp = "${cluster.contextUri}|${track.uid.ifBlank { track.uri }}"
        if (stamp == takeOverTried) return
        takeOverTried = stamp
        scope.launch { takeOverFromGoneDevice(cluster) }
    }

    private suspend fun takeOverFromGoneDevice(cluster: ClusterState) {
        val track = cluster.track
        val at = cluster.positionNow()
        log.i("the device that held the stream left the cluster, " +
                "taking it back here at ${at}ms of '${track.title}' " +
                "paused=${!cluster.isPlaying}"
        )
        resumeUri = ""
        resumeAt = 0L
        startLocal(track, cluster.contextUri, cluster.contextIndex, at, playing = cluster.isPlaying)
    }

    /**
     * Another client moved the account's stream onto this phone from its own
     * device picker: the cluster flips the active device to this one long
     * before any command lands here. If nothing picks the stream up the phone
     * sits silent while the server waits for it, and once it gives up the
     * phone vanishes from every "Listening on" list. The flip is honored even
     * over a loaded engine: without the claim the server keeps serving the
     * old device's machine, so every control stays gated by its restrictions
     * and queue edits aimed here die as a 202 no-op. A pending remote play, a
     * held machine row or a playing ad is a mid-transition window and left
     * for the next cluster read. The state's own age is not a signal here:
     * a transfer from a desktop that had been paused for minutes carries a
     * timestamp just as old, and refusing it is what made "change music from
     * my pc to my android" do nothing — the flip itself, seen once, is the
     * freshness marker.
     */
    private fun watchForIncomingTransfer(cluster: ClusterState) {
        if (cluster.activeDeviceId != deviceId) return
        if (activeSeen.isBlank() || activeSeen == deviceId) return
        if (pendingActive() || held != null) return
        if (player.state.value.trackUri.startsWith(AD_PREFIX)) return
        val track = cluster.track
        if (track.uri.isBlank() || track.isAd) return
        val stamp = "${cluster.contextUri}|${track.uid.ifBlank { track.uri }}"
        if (stamp == takeOverTried) return
        takeOverTried = stamp
        log.i("the stream was moved here, taking it at ${cluster.positionNow()}ms " +
                "of '${track.title}' paused=${!cluster.isPlaying}" +
                if (player.hasSource) " over the loaded '${player.state.value.trackUri.takeLast(12)}'" else ""
        )
        scope.launch { takeBackHere() }
    }

    private fun publishDevices(cluster: ClusterState) {
        val active = cluster.activeDevice
        val localPlaybackActive = connect.holdsStream ||
                (player.hasSource && !state.controllingRemote &&
                        (player.isPlaying || remoteTarget().isBlank()))
        val mine = (active != null && active.id == deviceId) || localPlaybackActive
        val label = if (localPlaybackActive) Device.broadcastName(context) else active?.name.orEmpty()
        val effectiveActiveId = if (localPlaybackActive) deviceId else active?.id.orEmpty()
        val remote = cluster.remote.map { it.name }
        var rawDevices = withLocalDevice(cluster)
        rawDevices = withLanDevices(rawDevices)
        val devices = if (localPlaybackActive) {
            rawDevices.map { it.copy(active = it.id == deviceId) }
        } else {
            rawDevices
        }
        val noneActive = active == null && !player.hasSource && !localPlaybackActive
        val remoteActive = !mine && !noneActive && !localPlaybackActive
        val connectedLabel = if (mine) localOutputLabel() else label
        if (state.devices != devices || state.activeDeviceName != label ||
            state.controllingRemote != remoteActive
        ) {
            log.i("devices=${devices.size} active='$label' ours=$mine " +
                    "injected=${cluster.devices.none { it.id == deviceId }} " +
                    "inferred=${cluster.activeInferred} remote=${remote.joinToString("|")}"
            )
        }
        state = state.copy(
            devices = devices,
            activeDeviceName = label,
            activeDeviceId = effectiveActiveId,
            controllingRemote = remoteActive,
            remoteCanSeek = !remoteActive || !cluster.disallowSeeking,
            remoteCanSkipPrev = !remoteActive || cluster.canSkipPrev,
            remoteCanShuffle = !remoteActive || cluster.canShuffle,
            remoteCanRepeat = !remoteActive || (cluster.canRepeatContext || cluster.canRepeatTrack),
            connectedDevice = connectedLabel,
            isBluetoothOutput = !remoteActive && isLocalBluetooth(),
        )
        if (active != null && !mine && player.hasSource && held == null) {
            log.i("the stream moved to '$label', releasing this device's engine")
            player.stop()
        }
    }

    /**
     * The account's device list only names devices the server knows about, so
     * while the player registration has not landed (or failed) this phone is
     * invisible in "Listening on". Synthesize the local row so it can always
     * be picked; the server row replaces it once the registration answers.
     */
    private fun withLocalDevice(cluster: ClusterState): List<ConnectDevice> {
        val fromServer = cluster.devices
        val isMineActive = cluster.activeDeviceId == deviceId ||
                connect.holdsStream ||
                (player.hasSource && !state.controllingRemote &&
                        (player.isPlaying || remoteTarget().isBlank()))
        if (fromServer.any { it.id == deviceId }) {
            return fromServer.map { dev ->
                if (dev.id == deviceId) {
                    dev.copy(kind = localOutputKind(), local = true, active = isMineActive)
                } else {
                    if (isMineActive) dev.copy(active = false) else dev
                }
            }
        }
        return fromServer + localDeviceRow(active = isMineActive)
    }

    /**
     * The devices the local network browse found join the cluster's rows:
     * the ones the server already knows keep their server row, the ones it
     * does not — idle speakers, consoles and TVs only mDNS can see — get a
     * row of their own, so they can finally be picked from here directly.
     */
    private fun withLanDevices(devices: List<ConnectDevice>): List<ConnectDevice> {
        if (lanDevices.isEmpty()) return devices
        val known = devices.mapTo(HashSet()) { it.id }
        val extra = lanDevices
            .filterNot { known.contains(it.deviceId) }
            .map { it.asConnectDevice(active = state.activeDeviceId == it.deviceId) }
        return if (extra.isEmpty()) devices else devices + extra
    }

    private fun lanRow(deviceId: String): LanDevice? =
        lanDevices.firstOrNull { it.deviceId == deviceId }

    private fun LanDevice.asConnectDevice(active: Boolean): ConnectDevice = ConnectDevice(
        id = deviceId,
        name = name,
        kind = kind,
        canPlay = true,
        volume = 0,
        volumeSteps = 0,
        isControllable = true,
        disableVolume = false,
        supportsTransfer = true,
        supportsLogout = false,
        supportsCommandRequest = false,
        supportsSleepTimer = false,
        isObservable = true,
        audioQuality = "",
        brand = brand,
        model = model,
        softwareVersion = "",
        license = "",
        active = active,
        local = false,
        lan = true,
    )

    /**
     * Picks a device the server has never heard of: first the ZeroConf
     * handshake logs the account in on it over the LAN, then a plain
     * transfer takes the stream there, so sleeping speakers, consoles and
     * TVs stop needing the official app to be woken first.
     */
    private suspend fun selectLanDevice(lan: LanDevice) {
        log.i("device select '${lan.name}' -> waking it over the lan first")
        state = state.copy(
            controllingRemote = true,
            activeDeviceName = lan.name,
            activeDeviceId = lan.deviceId,
            connectedDevice = lan.name,
            isBluetoothOutput = false,
            devices = state.devices.map { it.copy(active = it.id == lan.deviceId) }
        )
        val woke = connect.wakeLan(lan)
        if (!woke) {
            log.w("device select: '${lan.name}' could not be woken, the stream stays where it is")
            cluster?.let { publishDevices(it) }
            return
        }
        val wasPlaying = player.hasSource && player.isPlaying
        if (wasPlaying) {
            log.i("device select: pausing this phone's audio for the lan handoff")
            player.pause()
        }
        handoffAwayAt = SystemClock.elapsedRealtime()
        connect.holdsStream = false
        val ok = connect.transferTo(lan.deviceId)
        if (!ok) {
            log.w("device select: the transfer to '${lan.name}' was refused")
            handoffAwayAt = 0L
            connect.holdsStream = player.hasSource
            if (wasPlaying) player.resume()
        }
        state = state.copy(
            controllingRemote = true,
            activeDeviceName = lan.name,
            activeDeviceId = lan.deviceId,
            connectedDevice = lan.name,
            isBluetoothOutput = false,
            devices = state.devices.map { it.copy(active = it.id == lan.deviceId) }
        )
    }

    private fun localOutputLabel(): String = LocalOutput.label(context)

    private fun isLocalBluetooth(): Boolean = LocalOutput.isBluetoothActive(context)

    /**
     * The local row's glyph follows what the sound is actually coming out
     * of: the phone's own speaker keeps the phone, a docked car head unit
     * wears the car, something worn on the head gets the headset, and a
     * Bluetooth or wired speaker that is not worn gets the speaker.
     */
    private fun localOutputKind(): DeviceKind = when {
        LocalOutput.isCarDocked(context) -> DeviceKind.CAR
        localOutputLabel().isBlank() -> DeviceKind.PHONE
        LocalOutput.isHeadsetWorn(context) -> DeviceKind.HEADPHONES
        else -> DeviceKind.SPEAKER
    }

    private var externalOutputSeen = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            if (state.controllingRemote) return
            scope.launch { pauseOnOutputLost() }
        }
    }

    private val localOutputWatcher = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshLocalOutput()
            resumeOnOutputGained(addedDevices)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshLocalOutput()
        }
    }

    private fun refreshLocalOutput() {
        if (state.controllingRemote) return
        val label = localOutputLabel()
        val kind = localOutputKind()
        val bt = isLocalBluetooth()
        if (label.isNotBlank()) externalOutputSeen = true
        if (state.connectedDevice == label &&
            state.isBluetoothOutput == bt &&
            state.devices.firstOrNull { it.local }?.kind == kind
        ) return
        state = state.copy(
            connectedDevice = label,
            isBluetoothOutput = bt,
            devices = state.devices.map {
                if (it.local) it.copy(kind = kind) else it
            }
        )
        if (label.isBlank() && externalOutputSeen) {
            externalOutputSeen = false
            scope.launch { pauseOnOutputLost() }
        }
    }

    private fun resumeOnOutputGained(addedDevices: Array<out AudioDeviceInfo>) {
        if (state.controllingRemote) return
        val bluetooth = addedDevices.any { LocalOutput.isBluetooth(it.type) }
        val wired = addedDevices.any { LocalOutput.isWired(it.type) }
        val allowed = (bluetooth && resumeOnConnectEnabled()) ||
                (wired && resumeOnHeadphoneEnabled())
        if (!allowed) return
        scope.launch { resumeLocalAfterOutputGained() }
    }

    private suspend fun resumeLocalAfterOutputGained() {
        if (!player.hasSource || player.isPlaying) return
        val loadedUri = player.state.value.trackUri
        val loadedArtist = artistUriOf(loadedUri)
        if (loadedArtist.isNotBlank() && ArtistBanStore.banned(context, loadedArtist)) {
            log.i("output gained: resume of '$loadedUri' blocked, artist is banned")
            return
        }
        log.i("output gained: resuming the engine here")
        player.resume()
        state = state.copy(isPlaying = true, isBuffering = false)
        publishLocalFromEngine(playing = true)
    }

    private suspend fun pauseOnOutputLost() {
        if (!pauseOnDisconnectEnabled()) return
        if (!player.hasSource || !player.isPlaying) return
        log.i("output lost: the bluetooth or wired device is gone, pausing locally")
        player.pause()
        state = state.copy(isPlaying = false, isBuffering = false)
        reportPaused()
    }

    private fun localDeviceRow(active: Boolean): ConnectDevice = ConnectDevice(
        id = deviceId,
        name = Device.broadcastName(context),
        kind = localOutputKind(),
        canPlay = true,
        volume = 0,
        volumeSteps = 64,
        isControllable = true,
        disableVolume = false,
        supportsTransfer = true,
        supportsLogout = false,
        supportsCommandRequest = false,
        supportsSleepTimer = false,
        isObservable = true,
        audioQuality = "",
        brand = "spotify",
        model = "web_player",
        softwareVersion = "",
        license = "",
        active = active,
        local = true,
    )

    private fun reportQueueEdit(kind: QueueEditKind) {
        queueEditResult = QueueEditResult(queueEditResult.id + 1, kind)
    }

    private fun settlePendingQueue(cluster: ClusterState?) {
        if (pendingQueueOrder.isEmpty()) return
        val settled = SystemClock.elapsedRealtime() - pendingQueueAt > QUEUE_SETTLE_MAX_MS ||
            cluster?.queueRevision != pendingQueueRevision ||
            cluster != null && cluster.nextTracks
                .filter { it.isVisible }.map { it.uri } == pendingQueueOrder
        if (!settled) return
        log.i("queue edit settled after ${SystemClock.elapsedRealtime() - pendingQueueAt}ms, " +
            "the server order takes over")
        pendingQueueOrder = emptyList()
        pendingQueueRows = emptyList()
        pendingContextRows = emptyList()
    }

    private suspend fun settleQueueEdit() {
        repeat(QUEUE_SETTLE_TRIES) {
            delay(QUEUE_SETTLE_STEP_MS)
            if (pendingQueueOrder.isEmpty()) return
            if (!connect.refreshCluster(force = true)) return
            val cluster = connect.cluster.value ?: return
            if (cluster.queueRevision != pendingQueueRevision ||
                cluster.nextTracks.filter { it.isVisible }.map { it.uri } == pendingQueueOrder
            ) return
        }
    }

    private fun publishQueue(cluster: ClusterState?) {
        if (localQueueActive) {
            publishLocalQueueView()
            return
        }
        settlePendingQueue(cluster)
        val loaded = player.state.value.trackUri
        val anchor = (if (pendingActive()) pendingTrack else "")
            .ifBlank { loaded }
            .ifBlank { cluster?.track?.uri.orEmpty() }
        if (anchor.isNotBlank() && queuedTail.any { it.uri == anchor }) {
            queuedTail = queuedTail.filterNot { it.uri == anchor }
        }
        val server = cluster != null
        val live = connect.playback?.currentTrack?.contextUri.orEmpty()
        val clusterContext = cluster?.contextUri.orEmpty()
        val chain = chainFor()
        val searchActive = chainContext.startsWith("spotify:search:") || state.contextUri.startsWith("spotify:search:")
        val context = if (searchActive) {
            chainContext.ifBlank { state.contextUri }
        } else {
            live.takeIf { it.isNotBlank() && !it.startsWith("spotify:track:") }
                ?: chainContext.takeIf { it.isNotBlank() && chain.isNotEmpty() }
                ?: clusterContext.takeIf { it.isNotBlank() && !it.startsWith("spotify:track:") }
                    .orEmpty()
        }
        val single = clusterContext.startsWith("spotify:track:") ||
                clusterContext.startsWith("spotify:episode:")
        val follows = !searchActive && clusterContext.isNotBlank() &&
                (sameList(clusterContext, context) || (single && context.isBlank()))
        val smartActive = smartOn(cluster)
        // The same lagging echo on the sheet: while this device's engine is
        // the player and the cluster names a row it has already passed -
        // seconds after a skip, a pause or a replay - presenting that window
        // flips "Next from" back to the previous order until a fresher echo
        // lands. The chain tail below carries the rows the engine actually
        // follows instead.
        val echoLagsEngine = player.hasSource && cluster != null && cluster.track.uri.isNotBlank() &&
                cluster.track.uri != loaded &&
                (cluster.activeDeviceId.isBlank() || cluster.activeDeviceId == deviceId)
        val serverTracks = if (server && follows && !echoLagsEngine) {
            if (smartActive) cluster.fromContext else cluster.fromContext
                .filterNot { it.isEnhanced }
                .filterNot { bannedCachedUri(it.uri) }
        } else emptyList()
        val serverRows = serverTracks.map { it.asTrackItem() }
        val syncRemote = realtimeSyncEnabled() && remoteTarget().isNotBlank()
        // The session order is what this phone plays next, so it shows when
        // either the display context or the playing context names the session.
        val localRows = if (syncRemote) emptyList() else sessionQueue
            .takeIf {
                it.isNotEmpty() &&
                    (sameList(sessionQueueContext, context) ||
                        sameList(sessionQueueContext, chainContext.ifBlank { cluster?.contextUri.orEmpty() }))
            }
            ?.asSequence()
            ?.filterNot { bannedCachedUri(it) }
            ?.take(QUEUE_VIEW_MAX)
            ?.map { uri -> decorated[uri] ?: TrackItem(title = "", artist = "", uri = uri) }
            ?.toList()
            .orEmpty()
        val contextRows = if (pendingQueueOrder.isNotEmpty()) {
            pendingContextRows
                .map { it.filledFromDecorated() }
                .filterNot { bannedCachedUri(it.uri) }
        } else {
            localRows.ifEmpty { serverRows }
        }
        val radio = server && follows &&
                cluster.fromContext.let { it.isNotEmpty() && it.all { row -> row.isAutoplay } }
        val label = if (searchActive) {
            val q = Search.queryOfSearchUri(context)
            if (q.startsWith("spotify:")) "Search" else if (q.isNotBlank()) "\"$q\" in Search" else "Search"
        } else if (server && follows && !radio && !single) {
            cluster.contextDescription.ifBlank {
                state.queueContextLabel.takeIf { state.queueContext == context }.orEmpty()
            }.ifBlank { playlistLabelOf(context) }
        } else ""
        val queued = if (pendingQueueOrder.isNotEmpty()) {
            val shown = pendingQueueRows.mapTo(HashSet()) { it.uri }
            (pendingQueueRows + queuedTail.filterNot { it.uri in shown })
                .map { it.filledFromDecorated() }
                .filterNot { bannedCachedUri(it.uri) }
        } else if (server) {
            val onServer = cluster.queued
                .map { it.asTrackItem() }
                .filterNot { bannedCachedUri(it.uri) }
            val known = onServer.mapTo(HashSet()) { it.uri }
            (onServer + queuedTail.filterNot { it.uri in known })
                .filterNot { bannedCachedUri(it.uri) }
                .map { it.filledFromDecorated() }
        } else {
            queuedTail
                .map { it.filledFromDecorated() }
                .filterNot { bannedCachedUri(it.uri) }
        }
        val queuedUris = buildSet {
            if (server) cluster.queued.forEach { add(it.uri) }
            queued.forEach { add(it.uri) }
        }
        val chainFits = chainContext.isNotBlank() && (context.isBlank() || sameList(chainContext, context))
        val chainTail = if (anchor.isNotBlank() && chain.isNotEmpty() && chainFits) {
            val at = chain.indexOf(anchor)
            val from = when {
                at >= 0 -> at + 1
                resumeRow in chain.indices -> resumeRow
                else -> -1
            }
            if (from >= 0) {
                chain.drop(from).filterNot { it in queuedUris }.filterNot { bannedCachedUri(it) }
                    .distinct().take(20)
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }
        val knownUpcoming = contextRows.mapTo(HashSet()) { it.uri }
        val enhanced = if (remoteTarget().isBlank() && chainFits && smartActive) enhancedQueue(context) else emptyList()
        val enhancedTail = if (enhanced.isNotEmpty()) {
            enhancedUpcoming(context, anchor)
                .asSequence()
                .filterNot { it.uri in queuedUris }
                .filterNot { bannedCachedUri(it.uri) }
                .map { it.uri }
                .distinct()
                .take(20)
                .toList()
        } else {
            emptyList()
        }
        val tailUris = if (enhancedTail.isNotEmpty()) enhancedTail else if (contextRows.isEmpty()) chainTail else emptyList()
        val tailRowsFilled = tailUris.map { uri ->
            (decorated[uri] ?: TrackItem(title = "", artist = "", uri = uri))
                .copy(isEnhanced = enhanced.firstOrNull { it.uri == uri }?.enhanced == true)
        }
        val upcoming = if (enhancedTail.isNotEmpty()) {
            tailRowsFilled
        } else {
            (contextRows.map { it.filledFromDecorated() } +
                tailRowsFilled)
                .filterNot { it.uri == anchor }
        }
        // The queue sheet shows one flat list, so the same track must never
        // land twice: server echoes, tail publishing and shuffled arrangements
        // can each hand back a row the other section already carries.
        val queuedShown = queued.distinctBy { it.uri }
        val queuedUrisShown = queuedShown.mapTo(HashSet()) { it.uri }
        val upcomingShown = upcoming
            .filterNot { it.uri in queuedUrisShown }
            .distinctBy { it.uri }
            .map { row -> if (!smartActive && row.isEnhanced) row.copy(isEnhanced = false) else row }
        val previousRow = previousRowFor(anchor)
        val autoplay = autoplayEnabled()
        val nextRow = (queuedShown.filter { it.uri != anchor } + upcomingShown).firstOrNull()
        val sparse = ((if (enhancedTail.isNotEmpty()) emptyList() else contextRows) + queued)
            .filter { it.title.isBlank() || it.artist.isBlank() }.map { it.uri }
        val missing = (sparse + tailUris.filterNot { it in knownUpcoming } +
            listOfNotNull(previousRow, nextRow).filter { it.title.isBlank() }.map { it.uri })
            .filterNot { (decorated[it]?.artist?.isNotBlank() == true) || it in undecoratable }
            .distinct()
        if (missing.isNotEmpty()) scheduleDecorate(missing)
        if (queuedShown == state.queue && upcomingShown == state.queueFromContext &&
            context == state.queueContext && label == state.queueContextLabel &&
            previousRow == state.previousTrack && nextRow == state.nextTrack &&
            autoplay == state.autoplayOnEnd
        ) {
            return
        }
        state = state.copy(
            queue = queuedShown,
            queueFromContext = upcomingShown,
            queueContext = context,
            queueContextLabel = label,
            previousTrack = previousRow,
            nextTrack = nextRow,
            autoplayOnEnd = autoplay,
        )
        log.i("queue ${queuedShown.size} queued + ${upcomingShown.size} next from " +
                "'${label.ifBlank { context.ifBlank { "?" } }}' " +
                if (server) "the server" else "the list on screen"
        )
    }

    private fun rowItem(uri: String): TrackItem =
        decorated[uri] ?: TrackItem(title = "", artist = "", uri = uri)

    private fun TrackItem.filledFromDecorated(): TrackItem {
        val known = decorated[uri] ?: return this
        if (title.isNotBlank() && artist.isNotBlank()) return this
        return copy(
            title = title.ifBlank { known.title },
            artist = artist.ifBlank { known.artist },
            imageUrl = imageUrl ?: known.imageUrl,
            durationMs = durationMs.takeIf { it > 0L } ?: known.durationMs,
            albumUri = albumUri.ifBlank { known.albumUri },
            artistUri = artistUri.ifBlank { known.artistUri },
            artistUris = artistUris.ifEmpty { known.artistUris },
        )
    }

    private fun previousRowFor(anchor: String): TrackItem? {
        val chain = chainFor()
        val chainAt = rowOf(chain, anchor)
        if (chainAt > 0 && chain[chainAt - 1] != anchor) {
            return rowItem(chain[chainAt - 1])
        }
        val cluster = connect.cluster.value ?: return null
        val window = cluster.window()
        var cursor = cluster.anchorOf(anchor) - 1
        while (cursor in window.indices && !window[cursor].isVisible) cursor--
        return window.getOrNull(cursor)
            ?.takeIf { it.isVisible && it.uri != anchor }
            ?.asTrackItem()
            ?.let { it.filledFromDecorated() }
    }

    private fun isContainerUri(uri: String): Boolean =
        collectionContext(uri) ||
            uri.startsWith("spotify:playlist:") ||
            uri.startsWith("spotify:album:") ||
            uri.startsWith("spotify:artist:") ||
            uri.startsWith("spotify:show:")

    /**
     * Whether two context uris name the same list. Liked Songs goes by two
     * names: the screen plays spotify:collection:tracks and the server answers
     * with spotify:user:<id>:collection. Compared as plain strings, the order
     * built for one name was not used under the other: the cluster update
     * re-shuffled the list under the server's name, and skips, the queue view
     * and gapless then no longer found the order they were looking for.
     */
    private fun sameList(a: String, b: String): Boolean =
        a == b || (likedSongsContext(a) && likedSongsContext(b))

    private fun likedSongsContext(uri: String): Boolean =
        uri == "spotify:collection:tracks" || (uri.startsWith("spotify:user:") && uri.endsWith(":collection"))

    private fun collectionContext(uri: String): Boolean =
        uri.startsWith("spotify:collection:") ||
            (uri.startsWith("spotify:user:") && uri.endsWith(":collection"))

    private fun playlistLabelOf(contextUri: String): String {
        if (collectionContext(contextUri)) {
            return "Liked Songs"
        }
        if (!contextUri.startsWith("spotify:playlist:")) return ""
        playlistNames[contextUri]?.let { return it }
        if (playlistNameTried.add(contextUri)) {
            scope.launch {
                val name = runSuspendCatching {
                    Krespot.collections.collection(context, contextUri, hydrateSaved = false)?.title
                }.getOrNull()?.trim().orEmpty()
                if (name.isBlank()) return@launch
                playlistNames[contextUri] = name
                log.i("context '$name' resolved for '${contextUri.takeLast(24)}'")
                publishQueue(connect.cluster.value)
                if (connect.holdsStream && player.hasSource) publishLocalFromEngine()
            }
        }
        return ""
    }

    private fun scheduleDecorate(uris: List<String>) {
        val wanted = uris.filter { it.isNotBlank() && it !in decorateInFlight }.distinct()
        if (wanted.isEmpty()) return
        decorateInFlight += wanted
        val generation = decorateGeneration
        scope.launch {
            val rows = try {
                runSuspendCatching { TrackSource.decorate(context, wanted) }.getOrDefault(emptyMap())
            } finally {
                decorateInFlight -= wanted.toSet()
            }
            if (!isActive || generation != decorateGeneration) return@launch
            wanted.forEach { uri -> if (rows[uri] == null || rows[uri]!!.artists.isBlank()) undecoratable += uri }
            rows.forEach { (uri, track) ->
                decorated[uri] = TrackItem(
                    title = track.title,
                    artist = track.artists,
                    uri = track.uri,
                    imageUrl = track.imageUrl.takeIf { it.isNotBlank() },
                    durationMs = track.durationMs,
                    isExplicit = track.explicit,
                    albumUri = track.albumUri,
                    albumName = track.album,
                    artistUri = track.artistUri,
                    artistUris = track.artistUris,
                    hasVideo = track.video,
                    isEnhanced = enhancedCached(uri),
                )
            }
            val currentDecorated = rows[state.trackUri]
            if (currentDecorated != null) {
                if (currentDecorated.explicit && !state.explicit) {
                    state = state.copy(explicit = true)
                }
                if (currentDecorated.imageUrl.isNotBlank() && state.coverUrl.isBlank()) {
                    state = state.copy(
                        coverUrl = currentDecorated.imageUrl,
                        title = state.title.ifBlank { currentDecorated.title },
                        artist = state.artist.ifBlank { currentDecorated.artists },
                        albumName = currentDecorated.album.ifBlank { state.albumName },
                    )
                }
            }
            log.i("decorated ${rows.size} of ${wanted.size} upcoming row(s)")
            publishQueue(connect.cluster.value)
            refreshVideoFlags()
        }
    }

    /** Lens-added rows reach the cluster without metadata; never play those blind. */
    private fun untitled(row: ClusterTrack): Boolean =
        row.title.isBlank() && decorated[row.uri] == null

    /**
     * Whether the row is one the enhance lens added, judged against the
     * cluster window (and the local lens answer as a fallback for rows the
     * server has not placed yet). Decoration refills metadata for lens rows
     * the cluster delivers bare, so it has to carry the flag itself or the
     * queue sheet loses the smart-shuffle marker the moment titles arrive.
     */
    private fun enhancedCached(uri: String): Boolean {
        val cluster = connect.cluster.value
        if (!smartOn(cluster)) return false
        val window = cluster?.window()
        if (window != null && window.any { it.uri == uri }) {
            return window.first { it.uri == uri }.isEnhanced
        }
        return enhancedQueue(enhancedFor).any { it.uri == uri && it.enhanced }
    }

    private fun screenContext(uri: String): String {
        val cluster = connect.cluster.value
        val known = connect.playback?.currentTrack?.contextUri.orEmpty()
        if (known.isNotBlank() && !known.startsWith("spotify:track:") && !known.startsWith("spotify:episode:")) {
            val inWindow = cluster?.takeIf { it.contextUri == known }?.window()?.any { it.uri == uri } ?: false
            val inChain = chainContext == known && chainRows.any { it == uri }
            if (inWindow || inChain) return known
            log.i("screen: '${uri.takeLast(12)}' is not part of the live context " +
                "'${known.takeLast(16)}', playing it on its own"
            )
        }
        if (screen.size >= 2 && screen.any { it == uri } && uri in chainRows) {
            return chainContext.takeIf { it.isNotBlank() && it != uri }.orEmpty()
        }
        return ""
    }

    private fun adoptLegacySessionPrefs() {
        if (sessionAccount.isBlank()) return
        val prefs = com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
        if (prefs.getString(chainContextKey, "").orEmpty().isNotBlank()) {
            prefs.edit()
                .remove(CHAIN_CONTEXT_PREF)
                .remove(CHAIN_ROWS_PREF)
                .remove(LAST_TRACK_ARTIST_PREF)
                .apply()
            return
        }
        prefs.edit()
            .putString(chainContextKey, prefs.getString(CHAIN_CONTEXT_PREF, "").orEmpty())
            .putString(chainRowsKey, prefs.getString(CHAIN_ROWS_PREF, "").orEmpty())
            .putString(lastArtistKey, prefs.getString(LAST_TRACK_ARTIST_PREF, "").orEmpty())
            .remove(CHAIN_CONTEXT_PREF)
            .remove(CHAIN_ROWS_PREF)
            .remove(LAST_TRACK_ARTIST_PREF)
            .apply()
    }

    /**
     * The context this phone last played is the only clue a cold start has:
     * the cluster comes back with the track, the position and the context uri
     * but with an empty next_tracks list, so the queue and both skips have
     * nothing to walk through. Persisting the context lets the next launch
     * fetch its row list from the API instead of showing an empty queue.
     */
    private fun rememberChain(contextUri: String) {
        if (!usableContext(contextUri)) return
        val rows = chainRows
        if (contextUri == rememberedChain && rows == rememberedRows) return
        rememberedChain = contextUri
        rememberedRows = rows
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .edit()
            .putString(chainContextKey, contextUri)
            .putString(chainRowsKey, rows.joinToString("\n"))
            .apply()
    }

    private fun restoredRows(): List<String> = com.quackify.backend.core.store.AppPrefs
        .prefs(context, CLIENT_PREFS)
        .getString(chainRowsKey, "").orEmpty()
        .split("\n")
        .filter { it.startsWith("spotify:") }

    private fun restoreChain(cluster: ClusterState) {
        if (chainRows.isNotEmpty() || chainContext.isNotBlank()) return
        if (restoreJob?.isActive == true) return
        val fromCluster = cluster.contextUri.takeIf { usableContext(it) }
        val contextUri = fromCluster
            ?: rememberedChain.takeIf { usableContext(it) }
            ?: com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
                .getString(chainContextKey, "").orEmpty().takeIf { usableContext(it) }
            ?: return
        if (cluster.nextTracks.isNotEmpty()) return
        val anchor = cluster.track.uri
        if (anchor.isBlank()) return
        if (anchor in restoreTried) return
        restoreTried += anchor
        val keptFor = com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getString(chainContextKey, "").orEmpty()
        val remembered = if (keptFor == contextUri) restoredRows() else emptyList()
        if (remembered.isNotEmpty() && anchor in remembered) {
            chainRows = remembered
            chainContext = contextUri
            val at = remembered.indexOf(anchor)
            resumeRow = if (at >= 0) at else -1
            log.i("restore: ${remembered.size} rows kept from the last session in " +
                    "'${contextUri.take(32)}' row=$at"
            )
            publishQueue(connect.cluster.value)
            return
        }
        if (remembered.isNotEmpty()) {
            log.i("restore: '${contextUri.take(32)}' does not hold '${anchor.takeLast(12)}', " +
                    "the track is its own context"
            )
            return
        }
        restoreJob = scope.launch {
            val rows = runSuspendCatching { rowsOf(contextUri) }.getOrNull().orEmpty()
            if (rows.isEmpty()) {
                log.w("restore: '${contextUri.take(32)}' gave no rows back")
                return@launch
            }
            if (chainRows.isNotEmpty() || chainContext.isNotBlank()) return@launch
            if (anchor !in rows) {
                log.i("restore: '${contextUri.take(32)}' does not hold '${anchor.takeLast(12)}', " +
                        "the track is its own context"
                )
                return@launch
            }
            chainRows = rows
            chainContext = contextUri
            rememberChain(contextUri)
            val at = rows.indexOf(anchor)
            resumeRow = if (at >= 0) at else -1
            log.i("restore: ${rows.size} rows in '${contextUri.take(32)}' at " +
                    "'${anchor.takeLast(12)}' row=$at"
            )
            publishQueue(connect.cluster.value)
        }
    }

    private fun usableContext(uri: String): Boolean =
        uri.isNotBlank() &&
            !uri.startsWith("spotify:track:") &&
            !uri.startsWith("spotify:episode:") &&
            !uri.startsWith("spotify:ad:")

    private suspend fun rowsOf(contextUri: String): List<String> = when {
        contextUri.startsWith("spotify:collection:") ||
            contextUri.startsWith("spotify:user:") -> {
            // Song ids only: no saved-in-library lookups for these pages.
            val detail = Krespot.collections.collection(context, contextUri, hydrateSaved = false)
                ?: return emptyList()
            fullRows(contextUri, detail.tracks.map { it.uri }, detail.total, detail.fetched)
        }
        contextUri.startsWith("spotify:album:") -> {
            val detail = Krespot.albums.album(context, contextUri) ?: return emptyList()
            detail.tracks.map { it.uri }
        }
        contextUri.startsWith("spotify:artist:") -> {
            val detail = Krespot.artists.artist(context, contextUri) ?: return emptyList()
            detail.topTracks.map { it.uri }
        }
        contextUri.startsWith("spotify:playlist:") -> {
            // Song ids only: no saved-in-library lookups for these pages.
            val detail = Krespot.collections.collection(context, contextUri, hydrateSaved = false)
                ?: return emptyList()
            fullRows(contextUri, detail.tracks.map { it.uri }, detail.total, detail.fetched)
        }
        contextUri.startsWith("spotify:show:") -> {
            val detail = Podcasts.show(context, contextUri) ?: return emptyList()
            detail.episodes.map { it.uri }
        }
        else -> emptyList()
    }

    /** Walks the remaining pages so a long playlist hands over every row, not one page.
     * Pages are asked for at the server's own offset (rows fetched so far),
     * not at the count of usable rows kept: a page with unplayable or
     * removed entries keeps fewer rows than it fetched, and asking for the
     * next page at the kept count re-fetched rows and lost the tail. */
    private suspend fun fullRows(
        contextUri: String,
        first: List<String>,
        total: Int,
        firstFetched: Int,
    ): List<String> {
        var offset = if (firstFetched > 0) firstFetched else first.size
        if (first.isEmpty() || total <= offset) return first
        val all = ArrayList<String>(minOf(total, CONTEXT_ROWS_MAX))
        all += first
        while (offset < total && all.size < CONTEXT_ROWS_MAX) {
            val page = runSuspendCatching {
                Krespot.collections.collectionMore(context, contextUri, offset, hydrateSaved = false)
            }
                .getOrNull() ?: break
            if (page.fetched <= 0) break
            all += page.rows.map { it.uri }.filter { it.isNotBlank() }
            offset += page.fetched
        }
        return all
    }

    private fun fillChain(contextUri: String, rows: List<String>) {
        if (contextUri.startsWith("spotify:track:") || contextUri.startsWith("spotify:episode:")) return
        if (chainFullContext == contextUri && chainFullJob?.isActive != true) return
        chainFullContext = contextUri
        chainFullJob?.cancel()
        chainFullJob = scope.launch {
            val all = runSuspendCatching { rowsOf(contextUri) }.getOrNull().orEmpty()
            if (all.size <= rows.size) return@launch
            if (chainContext != contextUri || chainRows.size < rows.size || chainRows.size >= all.size) {
                return@launch
            }
            chainRows = all
            log.i("chain: ${all.size} rows, '${contextUri.takeLast(16)}' paged in full")
            publishQueue(connect.cluster.value)
        }
    }

    private fun captureChain(contextUri: String) {
        if (contextUri.isBlank()) {
            if (chainRows.isNotEmpty() || chainContext.isNotBlank()) {
                chainRows = emptyList()
                chainContext = ""
                resumeRow = -1
                log.i("chain: reset, this play carries no context")
            }
            return
        }
        if (contextUri.startsWith("spotify:track:") || contextUri.startsWith("spotify:episode:")) {
            log.d("chain: a single track carries no chain, keeping '${chainContext.takeLast(16)}'")
            return
        }
        if (contextUri != chainContext) {
            sessionQueue = emptyList()
            sessionQueueContext = ""
            shuffledContext = ""
        }
        val rows = screen
        if (rows.size < 2) {
            if (chainRows.isNotEmpty() || chainContext != contextUri) {
                chainRows = emptyList()
                chainContext = contextUri
                rememberChain(contextUri)
                resumeRow = -1
                log.i("chain: '${contextUri.takeLast(16)}' holds ${rows.size} row(s), " +
                    "the old chain does not follow"
                )
            }
            if (chainRows.isEmpty()) {
                scope.launch {
                    val fetched = runSuspendCatching { rowsOf(contextUri) }.getOrNull().orEmpty()
                    if (fetched.size < 2 || chainContext != contextUri || chainRows.isNotEmpty()) return@launch
                    chainRows = fetched
                    rememberChain(contextUri)
                    log.i("chain: ${fetched.size} rows fetched for '${contextUri.takeLast(16)}'")
                    publishQueue(connect.cluster.value)
                }
            }
            return
        }
        chainRows = rows
        chainContext = contextUri
        rememberChain(contextUri)
        resumeRow = -1
        log.i("chain: ${rows.size} rows in '${chainContext.ifBlank { "one track per row" }}' " +
                "from '${rows.first().takeLast(12)}'")
        fillChain(contextUri, rows)
    }

    private fun mirrorState(command: PlaybackCommand?) {
        if (command == null) return
        if (command.isControl) return
        learnMachineQueue(command)
        val track = command.currentTrack ?: return
        val session = playSession
        if (session != null && session.uri == track.uri) {
            session.machineTrack = track
            if (command.stateId.isNotBlank()) session.stateId = command.stateId
        }
        val loaded = player.state.value.trackUri
        val bothAds = loaded.startsWith(AD_PREFIX) && track.uri.startsWith(AD_PREFIX)
        if (!bothAds && player.hasSource && loaded.isNotBlank() && loaded != track.uri) {
            if (held?.uri != track.uri) {
                log.i("hold '${track.name}' until the engine leaves '${loaded.takeLast(12)}'")
            }
            held = track
            return
        }
        // The engine names this track optimistically: play() stamps the uri
        // before the source resolves, so the collector has not moved the
        // screen's identity yet. Repainting it from the command here would
        // show the next track's artwork while the previous one is still
        // audible (and leave it stranded there when the load fails). Hold
        // the identity until the engine actually starts the track; only a
        // blank block, where there is nothing to protect, adopts it early.
        val optimistic = player.hasSource && loaded == track.uri &&
                state.trackUri != track.uri && state.title.isNotBlank() &&
                !player.isPlaying
        if (optimistic) {
            if (held?.uri != track.uri) {
                held = track
                log.i("hold '${track.name}' until the engine really starts it")
            }
            return
        }
        held = null
        val local = player.hasSource
        val position = if (local) {
            player.positionMs
        } else {
            cluster?.takeIf { it.track.uri == track.uri }?.positionMs
                ?: command.currentState?.initialPositionMs
                ?: progress.positionMs
        }
        val duration = track.durationMs.takeIf { it > 0L } ?: progress.durationMs
        val nextArtistUri = if (track.uri != state.trackUri) artistUriOf(track.uri) else state.artistUri
        val nextAlbumUri = if (track.uri != state.trackUri) albumUriOf(track.uri) else state.albumUri
        val nextAlbumName = if (track.uri != state.trackUri) albumNameOf(track.uri) else state.albumName
        val nextUris = if (track.uri != state.trackUri) {
            (decorated[track.uri]?.artistUris).orEmpty().ifEmpty {
                state.artistUris.takeIf { state.artistUri == nextArtistUri && it.isNotEmpty() }.orEmpty()
            }
        } else {
            state.artistUris
        }
        state = state.copy(
            title = track.name,
            artist = track.artists,
            coverUrl = track.imageUrl,
            trackUri = track.uri,
            artistUri = nextArtistUri,
            artistUris = nextUris,
            artistNames = state.artistNames.takeIf { nextUris == state.artistUris }.orEmpty(),
            albumUri = nextAlbumUri,
            albumName = track.album.ifBlank { nextAlbumName },
            isPlaying = if (local) player.isPlaying else !command.paused,
            isBuffering = if (local) player.state.value.buffering else false,
            explicit = track.explicit,
            contextUri = track.contextUri.ifBlank {
                state.contextUri.takeUnless { it.startsWith("spotify:search:") }.orEmpty()
            },
            contextLabel = command.contextDescription.trim(),
        )
        hydrateArtistCredits()
        progress.set(position, duration)
    }

    /**
     * The state machine response carries the full context queue. Shows have
     * machine's episode list becomes the chain and decorates the queue.
     */
    private fun learnMachineQueue(command: PlaybackCommand) {
        if (command.tracks.size < 2) return
        if (machineLearned == command.stateMachineId) return
        val track = command.currentTrack ?: return
        val ctx = track.contextUri
        if (!ctx.startsWith("spotify:show:")) return
        machineLearned = command.stateMachineId
        val at = command.currentState?.trackIndex ?: -1
        command.tracks.forEach { row ->
            if (row.uri.isBlank()) return@forEach
            if (decorated[row.uri]?.title.isNullOrBlank()) {
                decorated[row.uri] = TrackItem(
                    title = row.name,
                    artist = row.artists,
                    uri = row.uri,
                    imageUrl = row.imageUrl.takeIf { it.isNotBlank() },
                    durationMs = row.durationMs,
                    isExplicit = row.explicit,
                    albumUri = row.albumUri,
                    albumName = row.album,
                    artistUri = if (row.uri.startsWith("spotify:episode:")) row.albumUri else "",
                )
            }
        }
        if (chainContext != ctx || chainRows.size < command.tracks.size) {
            chainContext = ctx
            chainRows = command.tracks.map { it.uri }
            if (at in chainRows.indices) resumeRow = at
            log.i("machine queue: ${chainRows.size} rows in '$ctx' at row $at")
            publishQueue(connect.cluster.value)
        }
    }

    private fun smokeReport(command: PlaybackCommand) {
        if (command.isControl) {
            applyControl(command)
            return
        }
        if (command.isReplaceState) {
            applyReplaceState(command)
            return
        }
        val track = command.currentTrack ?: return
        TrackUid.learn(command)
        log.i("push sm=${command.stateMachineId.take(10)} idx=${command.stateIndex} " +
                "state=${command.stateId.take(8)} tracks=${command.tracks.size} states=${command.states.size} " +
                "'${track.name}' ad=${command.isAd}"
        )
        if (remoteTarget().isNotBlank()) {
            log.i("push belongs to the remote device, this one stays quiet")
            return
        }
        val loaded = player.state.value.trackUri
        val bothAds = loaded.startsWith(AD_PREFIX) && track.uri.startsWith(AD_PREFIX)
        if (!command.isAd && !bothAds && !pendingActive() && player.hasSource && loaded != track.uri) {
            log.w("push ignored: the engine owns '${loaded.takeLast(12)}', the server names " +
                    "'${track.uri.takeLast(12)}' at idx=${command.stateIndex} " +
                    "sm=${command.stateMachineId.take(10)}"
            )
            return
        }
        if (!track.isDirect) player.prefetch(track.uri, connect.spclientHost)
        scope.launch {
            val snapshot = Snapshot.of(command, DebugSource.BEFORE_TRACK_LOAD, 0L, 0L, speed = 0.0)
            if (snapshot == null) {
                log.w("report: no snapshot")
                flushHeld()
                return@launch
            }
            val accepted = connect.report(snapshot)
            log.i("report before_track_load state=${command.stateId.take(8)} accepted=$accepted " +
                    "next=${connect.playback?.stateId?.take(8)}"
            )
            if (accepted && pendingActive() && track.uri == pendingTrack) {
                val index = pendingIndex
                clearPending()
                scope.launch { settleCluster(track.uri, index) }
            }
            val resume = resumePositionFor(track.uri)
                ?: command.currentState?.initialPositionMs?.takeIf { it > 0L }
                ?: cluster?.takeIf { it.track.uri == track.uri }?.positionMs?.takeIf { it > 0L }
                ?: 0L
            log.i("audio '${track.name}' from=${resume}ms direct=${track.isDirect} files=${track.files.size}"
            )
            val loaded = player.state.value.trackUri
            if (player.hasSource && loaded == track.uri) {
                log.i("audio already on '$loaded', not restarting")
                return@launch
            }
            player.play(track, connect.spclientHost, resume)
        }
    }

    private fun onPlayerEvent(event: PlayerEvent) {
        if (localQueueActive) {
            onLocalPlayerEvent(event)
            return
        }
        val command = connect.playback
        if (command == null) {
            when (event) {
                is PlayerEvent.Started -> {
                    streamFailedUri = ""
                    if (event.uri.isNotBlank() && event.uri == player.queuedNextUri) {
                        pendingReasonEnd = REASON_TRACKDONE
                        openPlaySession(event.uri, player.positionMs)
                        log.i("gapless: the engine moved to '${event.uri.takeLast(12)}' on its own")
                        scope.launch { adoptEngineAdvance(event.uri) }
                        return
                    }
                    openPlaySession(event.uri.ifBlank { state.trackUri }, player.positionMs)
                    scope.launch {
                        publishLocalFromEngine()
                        queueGaplessNext(event.uri.ifBlank { state.trackUri })
                    }
                }
                is PlayerEvent.Seeked -> scope.launch { publishLocalFromEngine(event.positionMs) }
                is PlayerEvent.Ended -> {
                    val ended = event.uri.ifBlank { player.state.value.trackUri }
                    if (seamlessEnabled() && player.currentUri != ended) {
                        log.i("player ended '$ended', the queued track takes over without a restart")
                        endPlaySession(ended, REASON_TRACKDONE)
                        return
                    }
                    log.i("player ended '$ended' with no command, advancing on this phone")
                    scope.launch {
                        endPlaySession(ended, REASON_TRACKDONE)
                        advance(ended)
                    }
                }
                is PlayerEvent.Failed -> {
                    log.w("player failed with no command: ${event.message}")
                    if (StreamSources.locked(context) != null && event.message != "focus") {
                        scope.launch { lockedStreamFailedSignal++ }
                    }
                    presentStreamFailure(null)
                    gaplessQueuedUri = ""
                    if (videoActive()) {
                        fallbackFromVideo()
                        return
                    }
                    flushHeld()
                }
                is PlayerEvent.Progress -> Unit
            }
            return
        }
        val track = command.currentTrack
        val ad = command.isAd
        val raw = if (ad) AD_THRESHOLD_MS else player.positionMs
        val duration = if (ad) AD_THRESHOLD_MS else player.durationMs
        val position = if (duration > 0L) raw.coerceAtMost(duration) else raw
        when (event) {
            is PlayerEvent.Started -> {
                streamFailedUri = ""
                val startedUri = event.uri.ifBlank { track?.uri.orEmpty() }
                if (event.uri.isNotBlank() && event.uri == player.queuedNextUri) {
                    pendingReasonEnd = REASON_TRACKDONE
                    openPlaySession(startedUri, position)
                    log.i("gapless: the engine moved to '${event.uri.takeLast(12)}' on its own")
                    scope.launch { adoptEngineAdvance(event.uri) }
                    return
                }
                openPlaySession(startedUri, position)
                log.i("player started pos=$position dur=${player.durationMs}ms ad=$ad")
                scope.launch {
                    val snapshot = Snapshot.of(
                        command,
                        DebugSource.STARTED_PLAYING,
                        positionMs = position,
                        previousPositionMs = 0L,
                        speed = if (player.isPlaying) 1.0 else 0.0,
                        paused = !player.isPlaying,
                        durationMs = duration,
                        format = player.format.takeIf { it > 0 }?.toString().orEmpty(),
                        bitrate = player.bitrate,
                        quality = player.quality,
                        videoOn = canvasOn,
                    )
                    if (snapshot == null) {
                        log.w("started: no snapshot")
                        return@launch
                    }
                    val accepted = connect.report(snapshot)
                    if (track != null && !track.isAd && track.uri == startedUri) {
                        connect.melody.playbackStart(track, snapshot.stateId, position)
                        connect.melody.start(track, snapshot.stateId, position, paused = !player.isPlaying)
                        if (!track.isDirect) connect.melody.keysystem()
                        connect.melody.audioParams(track, position)
                    }
                    log.i("report started_playing accepted=$accepted pos=$position ad=$ad " +
                            "fmt=${snapshot.format} ${snapshot.bitrate}b ${snapshot.quality}"
                    )
                    if (realtimeSyncEnabled()) {
                        publishLocalFromEngine()
                    }
                }
                if (!ad) queueGaplessNext(event.uri.ifBlank { state.trackUri })
            }

            is PlayerEvent.Seeked -> {
                log.i("player seeked ${event.positionMs}ms")
                scope.launch {
                    val snapshot = Snapshot.of(
                        command,
                        DebugSource.SEEK,
                        positionMs = event.positionMs,
                        previousPositionMs = event.positionMs,
                        speed = 1.0,
                        videoOn = canvasOn,
                    )
                    snapshot?.let { connect.report(it) }
                }
            }

            is PlayerEvent.Ended -> {
                log.i("player ended at $raw clamped=$position dur=$duration ad=$ad")
                scope.launch {
                    val endedUri = event.uri.ifBlank { track?.uri.orEmpty() }
                    endPlaySession(endedUri, REASON_TRACKDONE)
                    if (ad) {
                        val thresholdSnapshot = connect.playback?.let {
                            Snapshot.of(
                                it,
                                DebugSource.PLAYED_THRESHOLD_REACHED,
                                positionMs = AD_THRESHOLD_MS,
                                previousPositionMs = AD_THRESHOLD_MS,
                                speed = 1.0,
                                durationMs = AD_THRESHOLD_MS,
                                videoOn = canvasOn,
                            )
                        }
                        val accepted = thresholdSnapshot?.let { connect.report(it) }
                        log.i("report played_threshold_reached accepted=$accepted ad=true")
                    }
                    val finalized = connect.playback?.let {
                        Snapshot.of(
                            it,
                            DebugSource.TRACK_DATA_FINALIZED,
                            positionMs = position,
                            previousPositionMs = position,
                            speed = 1.0,
                            durationMs = duration,
                            videoOn = canvasOn,
                        )
                    }
                    if (finalized == null) {
                        log.w("report track_data_finalized: no snapshot")
                    } else {
                        val accepted = connect.report(finalized)
                        log.i("report track_data_finalized accepted=$accepted ad=$ad pos=$position")
                    }
                    val ended = event.uri.ifBlank {
                        command.currentTrack?.uri.orEmpty().ifBlank { player.state.value.trackUri }
                    }
                    if (seamlessEnabled() && player.currentUri != ended) {
                        log.i("player ended '$ended', the queued track takes over without a restart")
                        return@launch
                    }
                    advance(ended)
                }
            }

            is PlayerEvent.Progress -> Unit

            is PlayerEvent.Failed -> {
                log.w("player failed: ${event.message}")
                if (StreamSources.locked(context) != null && event.message != "focus") {
                    scope.launch { lockedStreamFailedSignal++ }
                }
                val failedUri = presentStreamFailure(command)
                if (videoActive()) {
                    fallbackFromVideo()
                    return
                }
                if (gaplessQueuedUri.isNotBlank()) {
                    log.w("gapless: the queued '${gaplessQueuedUri.takeLast(12)}' failed to take over, advancing the hard way")
                    gaplessQueuedUri = ""
                    player.clearQueuedNext()
                    scope.launch { advance(failedUri) }
                    return
                }
                if (event.message.startsWith("license") || event.message.startsWith("licence")) {
                    scope.launch { blameTheStream(event.message) }
                    if (event.message.contains("429")) {
                        log.w("a 429 does not clear the block on screen, the last track keeps its metadata " +
                                "until the balance comes back")
                        return
                    }
                }
                flushHeld()
            }
        }
    }

    private suspend fun blameTheStream(message: String) {
        val fetched = connect.refreshCluster()
        val at = connect.cluster.value
        val active = at?.activeDeviceId.orEmpty()
        log.w("$message, active=${active.ifBlank { "?" }} ours=${active == deviceId} " +
                "playing=${at?.isPlaying} refreshed=$fetched " +
                "context='${at?.contextUri.orEmpty()}'"
        )
        when {
            active.isNotBlank() && active != deviceId ->
                log.w("the stream is held by another device, this account allows one at a time")
            active.isBlank() ->
                log.w("no active device in the cluster, so the 429 is not another device holding the stream")
            else ->
                log.w("this device holds the stream and was still refused, the 429 came from the edge")
        }
    }

    private fun openPlaySession(uri: String, positionMs: Long) {
        if (uri.isBlank() || uri.startsWith(AD_PREFIX) || localQueueActive) return
        val current = playSession
        if (current != null) {
            if (current.uri == uri) {
                pendingReasonEnd = ""
                return
            }
            closePlaySession(current, pendingReasonEnd.ifBlank { "endplay" })
        }
        pendingReasonEnd = ""
        playInternalPlayId += 1
        val machine = connect.playback
        playSession = PlaySession(
            uri = uri,
            machineTrack = machine?.tracks?.firstOrNull { it.uri == uri }
                ?: machine?.currentTrack?.takeIf { it.uri == uri },
            stateId = machine?.takeIf { it.currentTrack?.uri == uri }?.stateId.orEmpty(),
            startWallClock = System.currentTimeMillis(),
            startPositionMs = positionMs,
            lastPositionMs = positionMs,
            reasonStart = pendingReasonStart,
            internalPlayId = playInternalPlayId,
        )
        pendingReasonStart = REASON_TRACKDONE
    }

    private fun endPlaySession(uri: String, reasonEnd: String) {
        if (uri.isBlank()) return
        val session = playSession ?: return
        if (session.uri != uri) return
        closePlaySession(session, reasonEnd)
    }

    private fun closePlaySession(session: PlaySession, reasonEnd: String) {
        if (playSession === session) playSession = null
        pendingReasonEnd = ""
        scope.launch { finishPlaySession(session, reasonEnd) }
    }

    private suspend fun finishPlaySession(session: PlaySession, reasonEnd: String) {
        val track = session.machineTrack
            ?: commandFor(session.uri, chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() })
        if (track.isAd) return
        val machine = connect.playback
        val stateId = session.stateId.ifBlank {
            machine?.takeIf { it.currentTrack?.uri == session.uri }?.stateId.orEmpty()
        }
        val duration = session.durationMs.takeIf { it > 0L } ?: track.durationMs
        val msPlayed = when (reasonEnd) {
            REASON_TRACKDONE if session.playedMs > 0L -> session.playedMs
            REASON_TRACKDONE if duration > 0L ->
                (duration - session.startPositionMs).coerceIn(0L, duration)

            else -> session.playedMs
        }
        if (msPlayed <= 0L) return
        val nextPlaybackId = machine?.takeIf { it.currentTrack?.uri == session.uri }
            ?.following()?.stateId.orEmpty()
        val sent = connect.melody.streamFinished(
            track = track,
            stateId = stateId,
            nextPlaybackId = nextPlaybackId,
            internalPlayId = session.internalPlayId,
            startPositionMs = session.startPositionMs,
            endPositionMs = session.lastPositionMs,
            durationMs = duration,
            startWallClock = session.startWallClock,
            reasonStart = session.reasonStart,
            reasonEnd = reasonEnd,
            msPlayed = msPlayed,
        )
        // The same listen also goes to the account's event ingestion: that
        // record, not the stream itself, is what moves the track into the
        // server-side recents feed every other client reads.
        if (!track.isAd && track.uri.startsWith("spotify:track:")) {
            val identity = ListenReporter.Started(
                uri = track.uri,
                uid = connect.cluster.value?.track
                    ?.takeIf { it.uri == session.uri }?.uid.orEmpty(),
                contextUri = chainContext.ifBlank { connect.cluster.value?.contextUri.orEmpty() },
                contextIndex = -1,
            )
            val reported = ListenReporter.reportLeft(
                this.context,
                ListenReporter.Left(
                    started = identity,
                    msPlayed = msPlayed,
                    msDuration = duration,
                    reasonEnd = reasonEnd,
                ),
            )
            if (reported) {
                log.i("listen report filed for '${track.uri.takeLast(16)}' (${msPlayed}ms)")
            }
        }
        log.i("stream '${session.uri.takeLast(16)}' verified=$sent played=${msPlayed}ms reason=$reasonEnd")
    }

    private fun trackPlaySession(playing: PlayerState) {
        val session = playSession ?: return
        if (playing.trackUri != session.uri) return
        if (playing.durationMs > 0L) session.durationMs = playing.durationMs
        if (playing.playing) {
            val delta = playing.positionMs - session.lastPositionMs
            if (delta in 1..5000L) session.playedMs += delta
        }
        session.lastPositionMs = playing.positionMs
    }

    private fun threshold(playing: PlayerState) {
        // A catalogue stream is real once a format resolved on it. The
        // alternate source carries none — its streams are real by the time
        // their state exists at all — so the gate guards the Spotify-sourced
        // states only, and a listen made through the alternate counts into
        // the server-side recents exactly like one made through the
        // catalogue instead of never landing there at all.
        if (playing.format <= 0 && playing.source == StreamSource.SPOTIFY) return
        if (playing.positionMs < THRESHOLD_MS) return
        if (playing.trackUri.isBlank() || thresholdTrack == playing.trackUri) return
        thresholdTrack = playing.trackUri
        log.i("threshold at ${playing.positionMs}ms '${playing.trackUri}'")
        scope.launch {
            val command = connect.playback ?: return@launch
            val snapshot = Snapshot.of(
                command,
                DebugSource.PLAYED_THRESHOLD_REACHED,
                positionMs = playing.positionMs,
                previousPositionMs = playing.positionMs,
                speed = 1.0,
                durationMs = playing.durationMs,
                format = playing.format.takeIf { it > 0 }?.toString().orEmpty(),
                bitrate = playing.bitrate,
                quality = playing.quality,
            )
            val accepted = snapshot?.let { connect.report(it) }
            log.i("report played_threshold_reached accepted=$accepted pos=${playing.positionMs}")
        }
    }

    private fun chainFor(): List<String> {
        if (chainContext.isBlank()) return emptyList()
        if (chainContext == TrackDownloads.LOCAL_QUEUE_CONTEXT) return chainRows
        if (chainContext.startsWith("spotify:search:")) return chainRows
        val cluster = connect.cluster.value
        val playing = cluster?.contextUri.orEmpty()
        if (playing.isNotBlank() && playing != chainContext) {
            val single = playing.startsWith("spotify:track:") ||
                playing.startsWith("spotify:episode:")
            val barren = cluster == null || cluster.nextTracks.isEmpty()
            val holds = cluster?.track?.uri?.let { it in chainRows } == true
            if ((!single && !barren) || (single && !holds)) {
                log.w("chain '$chainContext' is not the playing context '$playing', following the server")
                return emptyList()
            }
            log.i("chain '$chainContext' kept, the server still names " +
                    "'${playing.takeLast(12)}' with ${cluster?.nextTracks?.size ?: 0} next row(s)")
        }
        return chainRows
    }

    private fun rowOf(rows: List<String>, uri: String): Int {
        if (uri.isBlank()) return -1
        if (resumeRow in rows.indices && rows[resumeRow] == uri) return resumeRow
        return rows.indexOfFirst { it == uri }
    }

    private suspend fun advance(ended: String) {
        if (advancing) {
            log.w("advance: already running for the track that just ended, not chaining a second time")
            return
        }
        advancing = true
        try {
            runAdvance(ended)
        } finally {
            advancing = false
        }
    }

    private suspend fun runAdvance(endedIn: String) {
        if (sleepEndOfTrackArmed) {
            sleepEndOfTrackArmed = false
            log.i("sleep timer: '${endedIn.takeLast(12)}' ended, stopping instead of advancing")
            player.pause()
            reportPaused()
            state = state.copy(sleepTimer = null, sleepTimerEndsAtMs = 0L)
            return
        }
        if (localQueueActive) {
            advanceLocal(endedIn)
            return
        }
        val rows = chainFor()
        val at = rowOf(rows, endedIn)
        if (at >= 0) resumeRow = at + 1
        val server = connect.cluster.value
        val serverQueued = server?.queued.orEmpty()
        val queued = queuedTail.firstOrNull()
        val next = when {
            connect.playback == null -> null
            queued != null || serverQueued.isNotEmpty() -> awaitServerNext(endedIn)
            else -> serverNext(endedIn)
        }
        var moved = next?.currentTrack
        // A server pick that names a row the list already played is the
        // machine echoing its own wrap (or a stale push), not a continuation.
        // The client owes the repeat check the server omits, so with repeat
        // off the pick is dropped and the list is treated as ended.
        if (moved != null && at > 0 && !repeatContextOn(server)) {
            val movedAt = rows.indexOf(moved.uri)
            val fromQueue = moved.uri == queued?.uri || serverQueued.any { it.uri == moved.uri }
            if (!fromQueue && movedAt in 0 until at) {
                log.i("advance: the server named '${moved.name}' at row $movedAt behind the " +
                        "ended row $at, treating the context as ended"
                )
                moved = null
            }
        }
        val engine = player.state.value.trackUri
        val engineOnEnded = engine.isBlank() || engine == endedIn ||
                (endedIn.startsWith(AD_PREFIX) && engine.startsWith(AD_PREFIX))
        if (!engineOnEnded) {
            log.i("advance: the engine already moved to '${engine.takeLast(12)}', nothing to do")
            return
        }
        if (repeatTrackOn(server) && endedIn.isNotBlank() && !endedIn.startsWith(AD_PREFIX)) {
            log.i("advance -> repeating '${endedIn.takeLast(12)}' (repeat one)")
            playTrack(
                endedIn,
                chainContext.ifBlank { server?.contextUri.orEmpty() },
                if (at >= 0) at else -1,
            )
            return
        }
        val fromQueue = moved != null &&
                (moved.uri == queued?.uri || serverQueued.any { it.uri == moved.uri })
        // With shuffle on, a song that ends on its own moves on in this
        // phone's shuffle order: the order the queue sheet shows and skip
        // next walks. Following the server's next here (its state machine
        // keeps Spotify's own shuffle) meant skips and natural ends walked
        // two different orders. Songs the user queued, and any ad the server
        // puts next, still come first; after an ad the order picks up where
        // it left off.
        val orderContext = chainContext.ifBlank { server?.contextUri.orEmpty() }
        val serverOwnsNext = fromQueue || queued != null || serverQueued.isNotEmpty() ||
            moved?.uri?.startsWith(AD_PREFIX) == true || enhancedQueue(orderContext).isNotEmpty()
        if (!serverOwnsNext && shuffleOwnsOrder(server)) {
            if (sessionQueue.firstOrNull() == endedIn) sessionQueue = sessionQueue.drop(1)
            val orderAt = sessionQueue.indexOfFirst { it != endedIn && !bannedCachedUri(it) }
            if (orderAt >= 0) {
                val pick = sessionQueue[orderAt]
                sessionQueue = sessionQueue.drop(orderAt + 1)
                log.i("advance -> '${pick.takeLast(12)}' from the shuffle order, ${sessionQueue.size} left")
                playTrack(pick, orderContext, -1)
                return
            }
            if (!endedIn.startsWith(AD_PREFIX)) {
                finishShuffleOrder(endedIn, orderContext, server)
                return
            }
        }
        if (next != null && moved != null) {
            // The server machine walks the arrangement the sheet wrote too;
            // its pick spends the rows up to itself so the ladder below
            // never replays what already played.
            val at = rearrangedUris.indexOf(moved.uri)
            if (at >= 0) rearrangedUris = rearrangedUris.drop(at + 1)
            log.i("advance -> '${moved.name}' from the server, the context stays put " +
                    "sm=${next.stateMachineId.take(10)} queued=$fromQueue"
            )
            queuedTail = queuedTail.filterNot { it.uri == moved.uri }
            startFromServer(next, moved)
            return
        }
        val enhancedContext = chainContext.ifBlank { server?.contextUri.orEmpty() }
        if (enhancedQueue(enhancedContext).isNotEmpty()) {
            val upcoming = enhancedUpcoming(enhancedContext, endedIn)
            val pick = upcoming.firstOrNull { !bannedCachedUri(it.uri) }?.uri
            if (!pick.isNullOrBlank() && pick != endedIn) {
                log.i("advance -> '${pick.takeLast(12)}' from the enhanced queue, " +
                        "${upcoming.size} upcoming"
                )
                playTrack(pick, enhancedContext, -1)
                return
            }
            log.i("advance: the enhanced queue ran out after '${endedIn.takeLast(12)}'")
        }
        // The flat arrangement a queue edit left standing outranks the
        // tail, the play order and the chain: a row dragged in the sheet
        // plays where it was dragged to, in the order the sheet left. Each
        // row is spent as it hands over, so the ladder below takes over
        // the moment the arrangement runs dry.
        if (rearrangedUris.isNotEmpty()) {
            val dragged = rearrangedUris.firstOrNull { it != endedIn && !bannedCachedUri(it) }
            if (dragged != null) {
                rearrangedUris = rearrangedUris.filterNot { it == dragged }
                log.i("advance -> '${dragged.takeLast(12)}' where the sheet put it, " +
                        "${rearrangedUris.size} still standing"
                )
                playTrack(dragged, chainContext.ifBlank { server?.contextUri.orEmpty() }, -1)
                return
            }
            rearrangedUris = emptyList()
        }
        if (queued != null && serverQueued.isNotEmpty() && serverQueued.none { it.uri == queued.uri }) {
            queuedTail = queuedTail.drop(1)
            log.w("advance: '${queued.uri.takeLast(12)}' is no longer queued on the server, skipping it")
        } else if (queued != null) {
            queuedTail = queuedTail.drop(1)
            publishQueue(server)
            log.i("advance -> the queued '${queued.title.ifBlank { queued.uri.takeLast(12) }}', " +
                    "the list resumes at row $resumeRow of ${rows.size}")
            playTrack(queued.uri, chainContext.ifBlank { server?.contextUri.orEmpty() }, -1)
            return
        }
        if (sameList(sessionQueueContext, chainContext.ifBlank { server?.contextUri.orEmpty() }) && sessionQueue.isNotEmpty()) {
            if (sessionQueue.firstOrNull() == endedIn) sessionQueue = sessionQueue.drop(1)
            val pick = sessionQueue.firstOrNull { !bannedCachedUri(it) }
            if (pick != null) {
                sessionQueue = sessionQueue.drop(sessionQueue.indexOf(pick) + 1)
                log.i("advance -> '${pick.takeLast(12)}' from the play order, ${sessionQueue.size} left")
                playTrack(pick, chainContext.ifBlank { server?.contextUri.orEmpty() }, -1)
                return
            }
        }
        if (shuffleOn(server) && !smartOn(server) && !endedIn.startsWith(AD_PREFIX)) {
            val shuffleRows = rows.ifEmpty {
                server?.window()?.filter { it.isVisible }?.map { it.uri }.orEmpty()
            }
            val shuffleContext = chainContext.ifBlank { server?.contextUri.orEmpty() }
            val tail = shuffleTail(shuffleContext, shuffleRows, endedIn)
                .filter { it.isNotBlank() && it != endedIn && !bannedCachedUri(it) }
            val pick = tail.firstOrNull()
            if (!pick.isNullOrBlank()) {
                sessionQueue = tail.drop(1)
                sessionQueueContext = shuffleContext
                log.i("advance -> '${pick.takeLast(12)}' from the shuffle order, ${tail.size} ahead")
                playTrack(pick, shuffleContext, rows.indexOf(pick))
                return
            }
        }
        // A banned artist's rows still sit in the chain the list started with;
        // walk past them so the run continues on the next playable row instead
        // of stopping dead the moment one comes up.
        while (resumeRow in rows.indices && bannedCachedUri(rows[resumeRow])) {
            log.i("advance: bypassing banned row $resumeRow '${rows[resumeRow].takeLast(12)}'")
            resumeRow++
        }
        if (resumeRow in rows.indices) {
            val row = rows[resumeRow]
            log.i("advance -> '$row' from the list that started it, row $resumeRow of ${rows.size} " +
                    "in '$chainContext'"
            )
            playTrack(row, chainContext, resumeRow)
            return
        }
        if (next != null && moved != null) {
            val at = rearrangedUris.indexOf(moved.uri)
            if (at >= 0) rearrangedUris = rearrangedUris.drop(at + 1)
            startFromServer(next, moved)
            return
        }
        val command = connect.playback
        if (command != null) {
            log.i("advance: no transition, state=${command.stateId.take(8)} " +
                    "idx=${command.stateIndex}/${command.states.size} adv=${command.currentState?.advanceIndex} " +
                    "track=${command.currentTrack?.uri?.takeLast(12)}"
            )
        }
        val cluster = connect.cluster.value ?: return
        if (cluster.window().none { it.uri == endedIn }) {
            log.w("advance: '$endedIn' is not in the cluster window, not guessing")
            return
        }
        val target = targetFrom(cluster, 0)
        // The cluster row the window still holds is not always a continuation:
        // the member PUT's own echo keeps spent rows seated there, and a row
        // the list already played is the context's wrap, not its next. The
        // same rule the server pick answers to above, so the context ends
        // (autoplay, when it is on) instead of cycling its tail forever.
        val replayed = target != null && at > 0 && !repeatContextOn(cluster) &&
                !target.track.isQueued &&
                rows.indexOf(target.track.uri) in 0 until at
        if (replayed) {
            log.i("advance: the cluster row '${target?.track?.title.orEmpty()}' at row " +
                    "${rows.indexOf(target?.track?.uri.orEmpty())} behind the ended row $at, " +
                    "treating the context as ended"
            )
        }
        if (target == null || target.track.uri == endedIn || replayed) {
            if (repeatContextOn(cluster) && !endedIn.startsWith(AD_PREFIX)) {
                val firstRow = rows.firstOrNull { it.isNotBlank() && it != endedIn }
                    ?: cluster.window().firstOrNull { it.isVisible && it.uri != endedIn }?.uri
                if (firstRow != null) {
                    log.i("advance -> wrapping to '${firstRow.takeLast(12)}' (repeat all)")
                    playTrack(
                        firstRow,
                        chainContext.ifBlank { cluster.contextUri },
                        rows.indexOf(firstRow),
                    )
                    return
                }
            }
            log.w("advance: end of the context at '${command?.currentTrack?.name ?: endedIn.takeLast(12)}'")
            autoplayFrom(endedIn)
            return
        }
        log.i("advance -> '${target.track.title}' from the cluster row")
        playTrack(target.track.uri, cluster.contextUri, target.index)
    }

    /** Rows the autoplay tail should not hand back: the recent play history,
     * the outgoing chain's own rows and anything already queued. The stations
     * seeded by similar tracks overlap heavily, so without this the same
     * songs return every time the context re-seeds. */
    private fun autoplayPlayedUris(): Set<String> = buildSet {
        // The diary runs newest first, so its head is the recent end:
        // take() is the last N plays. takeLast() once read the stale tail
        // instead — plays from weeks ago — so the ring never excluded
        // what it had just played, and the same handful came straight
        // back around.
        PlayHistory.all(context).take(AUTOPLAY_HISTORY).forEach { add(it.item.uri) }
        chainRows.forEach { add(it) }
        queuedTail.forEach { add(it.uri) }
    }

    /**
     * The diary's recency ladder, newest first. When a station holds
     * nothing the listener has not heard, the ring reads it backwards —
     * the rows heard longest ago lead — so the whole station takes its
     * turn instead of the same handful trading places with the chain
     * every generation.
     */
    private fun autoplayHeard(): List<String> =
        PlayHistory.all(context).take(AUTOPLAY_HISTORY).map { it.item.uri }

    private suspend fun autoplayFrom(ended: String) {
        if (ended.isBlank() || ended.startsWith(AD_PREFIX)) return
        if (!autoplayEnabled()) {
            log.i("autoplay: off, staying quiet at the end of the context")
            return
        }
        val seed = ended.takeIf { it.startsWith("spotify:track:") }
            ?: chainRows.lastOrNull { it.startsWith("spotify:track:") }
            ?: return
        val station = runSuspendCatching { Krespot.artists.artistRadio(context, seed) }.getOrNull()
        if (station.isNullOrBlank()) {
            log.w("autoplay: no station for '${seed.takeLast(12)}', staying quiet")
            return
        }
        val rows = runSuspendCatching { Krespot.collections.collection(context, station, hydrateSaved = false) }.getOrNull()
            ?.tracks
            ?.map { it.uri }
            ?.filter { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") }
            .orEmpty()
        val played = autoplayPlayedUris() + ended
        // The station seeded by the outgoing track overlaps the context it
        // came from heavily, so the fresh rows come first; the ring only
        // relaxes when the station holds nothing the diary has not heard,
        // and then it rotates by recency — the rows heard longest ago
        // leading — so the whole station takes its turn instead of the
        // complement of the moment trading places with itself.
        val fresh = rows.filterNot { it in played || bannedCachedUri(it) }
        val usable = if (fresh.isNotEmpty()) {
            fresh.shuffled()
        } else {
            val heard = autoplayHeard()
            rows.filterNot { it == ended || bannedCachedUri(it) }.sortedByDescending { heard.indexOf(it) }
        }
        if (usable.isEmpty()) {
            log.w("autoplay: the station '$station' holds only rows the list has played, staying quiet")
            return
        }
        val first = usable.first()
        log.i("autoplay -> '${first.takeLast(12)}' from the station '$station' " +
                "seeded by '${seed.takeLast(12)}', ${usable.size} of ${rows.size} row(s) shuffled"
        )
        chainRows = usable
        chainContext = station
        resumeRow = 0
        playTrack(first, station, 0)
    }

    private fun autoplayEnabled(): Boolean =
        com.quackify.backend.core.store.AppPrefs.prefs(context, CLIENT_PREFS)
            .getBoolean(AUTOPLAY_ON_END_PREF, true)

    private fun serverNext(ended: String): PlaybackCommand? {
        val command = connect.playback ?: return null
        val same = command.currentTrack?.uri.orEmpty() == ended
        val following = if (same) command.following() else command
        val track = following?.currentTrack ?: return null
        if (track.uri.isBlank() || track.uri == ended) return null
        if (same && !repeatContextOn(connect.cluster.value) && machineWrapsBack(command, following)) {
            log.i("advance: the machine wraps '${ended.takeLast(12)}' back to " +
                    "'${track.name}' without repeat, treating the context as ended"
            )
            return null
        }
        return following
    }

    /**
     * The machines wrap: the advance transition off a context's last row
     * points back at its first, whether or not the account repeats. The
     * server leaves that check to the client, so a transition landing on an
     * earlier track of the same machine is the wrap, not a pick.
     */
    private fun machineWrapsBack(command: PlaybackCommand, following: PlaybackCommand?): Boolean {
        val moved = following?.currentTrack ?: return false
        if (moved.isAd) return false
        val from = command.currentState ?: return false
        val to = following.currentState ?: return false
        return to.trackIndex < from.trackIndex
    }

    private suspend fun awaitServerNext(ended: String): PlaybackCommand? {
        serverNext(ended)?.let { return it }
        val until = System.currentTimeMillis() + ADVANCE_WAIT_MS
        while (System.currentTimeMillis() < until) {
            delay(120L.milliseconds)
            val engine = player.state.value.trackUri
            if (engine.isNotBlank() && engine != ended) return null
            serverNext(ended)?.let { return it }
        }
        log.i("advance: the server stayed on '${ended.takeLast(12)}' for ${ADVANCE_WAIT_MS}ms")
        return null
    }

    private suspend fun startFromServer(next: PlaybackCommand, track: CommandTrack) {
        if (remoteTarget().isNotBlank()) {
            log.i("advance: another device owns the stream, not starting the engine here")
            return
        }
        val from = next.currentState?.initialPositionMs ?: 0L
        log.i("advance -> '${track.name}' sm=${next.stateMachineId.take(10)} " +
                "state=${next.stateId.take(8)} tracks=${next.tracks.size} from=${from}ms"
        )
        player.play(track, connect.spclientHost, from)
        val snapshot = Snapshot.of(next, DebugSource.BEFORE_TRACK_LOAD, 0L, 0L, speed = 0.0)
        if (snapshot == null) {
            log.w("advance: no snapshot for '${track.name}'")
            return
        }
        val accepted = connect.report(snapshot)
        log.i("advance before_track_load accepted=$accepted state=${snapshot.stateId.take(8)}")
        if (accepted) settleCluster(track.uri, -1)
    }

    private fun playingUri(cluster: ClusterState): String =
        playingUri(cluster, navigatorState())

    private fun targetFrom(cluster: ClusterState, offset: Int): QueueTarget? =
        targetFrom(cluster, offset, navigatorState())

    private fun navigatorState(): QueueNavigatorState = QueueNavigatorState(
        engineUri = player.state.value.trackUri,
        commandedUri = connect.playback?.currentTrack?.uri.orEmpty(),
    )

    private companion object {
        const val KEY_LOOKAHEAD = 6

    const val AD_THRESHOLD_MS = 1000L
        const val AD_PREFIX = "spotify:ad:"
        const val THRESHOLD_MS = 30_000L
        const val CONFIRM_MS = 2500L
        const val CLUSTER_TRIES = 3
        const val DEVICE_WATCH_MS = 4_000L
        const val DEVICE_POLL_MS = 15_000L
        const val SKIP_SETTLE_MS = 600L
        const val REMOTE_TICK_MS = 1_000L
        const val RESYNC_MS = 3_000L

        const val SKIP_TRIES = 5
        const val SKIP_RETRY_MS = 400L
        const val PLAY_LAND_TRIES = 4
        const val CLUSTER_RETRY_MS = 400L
        const val RESTART_MS = 3000L
        const val PENDING_MS = 10_000L
        const val ADVANCE_WAIT_MS = 900L
        const val LIVE_STATE_MS = 30_000L
        const val ENHANCEMENT_SMART = "RECOMMENDATION"
        const val MODE_SETTLE_MS = 1200L
        const val MODE_OVERRIDE_MS = 8000L
        const val REMOTE_INTENT_MS = 10_000L
        /** How long after a handoff the claim loop stays quiet waiting for the other device's state. */
        const val HANDOFF_GRACE_MS = 15_000L
        const val BLANK = "blank"
        const val AUTOPLAY_WINDOW_MS = 30_000L
        const val AUTOPLAY_HISTORY = 50
        const val GONE_READS = 2
        const val TRANSFER_FRESH_MS = 120_000L
        const val ENHANCED_TAIL_MAX = 80
        const val PREV_TRACKS_MAX = 10

        /** How many context rows ride along on a member PUT as "next from". */
        const val PUBLISH_TAIL_MAX = 20
        /** How much of the play order the queue sheet and the state reports carry. */
        const val QUEUE_VIEW_MAX = 100
        const val SHUFFLE_HISTORY_MAX = 64
        const val PREV_HISTORY_MAX = 24
        const val CONTEXT_ROWS_MAX = 500
        /** The largest list shuffle loads in full; a bigger one falls back to Spotify's order. */
        const val SHUFFLE_ROWS_MAX = 10_000
        /**
         * How long a fully loaded list is reused before it is fetched again.
         * Was 5 minutes: a tap in a long playlist more than 5 minutes after
         * the last one downloaded the whole list again. A song added since is
         * caught by SHUFFLE_REFETCH_AFTER_MS.
         */
        const val SHUFFLE_SOURCE_MS = 30 * 60_000L
        /** A kept list older than this is fetched again for a song it lacks. */
        const val SHUFFLE_REFETCH_AFTER_MS = 60_000L
        /** How long a list that failed to load in full is left alone. */
        const val SHUFFLE_RETRY_MS = 5 * 60_000L
    }
}
