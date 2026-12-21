package com.quackify.app

import android.content.Context
import com.quackify.backend.connect.presence.PresenceLinkStore
import com.quackify.backend.connect.presence.PresenceTrack
import com.quackify.backend.connect.presence.RichPresenceLink
import com.quackify.backend.core.log.Logs
import com.quackify.compose.shell.ComposePlaybackState
import com.quackify.compose.shell.PlaybackProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow

/**
 * Feeds the listening-presence publisher from the live playback state.
 *
 * The card is refreshed only when something it shows changes — track, play
 * state, rate — never on a timer, and never on the position: the position
 * ticks every second, and a push per tick is far past what the service
 * accepts, so a watcher that keyed on it drowned the session in updates and
 * the card never stuck. The position is instead read fresh at publish time,
 * and each publish carries absolute timestamps built from it, so the
 * countdown the service draws stays correct for the rest of the track on
 * its own clock.
 *
 * The link is per-install (see [PresenceLinkStore]): playback from any app
 * account lands on the one linked chat session, which is what makes the
 * feature survive account switching.
 */
object PresenceWatcher {

    private val log = Logs.of(Logs.Module.PRESENCE)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var started = false

    private const val OPEN_URL = "https://open.spotify.com/track/"

    /**
     * Starts watching playback and publishing; safe to call once per process.
     * [readState] and [readProgress] read the same objects the UI reads, so
     * the snapshot system notifies this watcher exactly when the player
     * mutates them.
     *
     * The bridge handle itself is a plain volatile, invisible to snapshots:
     * a flow that read it directly observed nothing and never re-ran once
     * the bridge appeared. The watch instead rides [PlaybackHost.generation]
     * — a snapshot-backed counter that bumps when a bridge is minted — so
     * the flow re-subscribes to the live bridge's state the moment it
     * exists, and the state object it then reads is fully observable.
     */
    fun start(
        context: Context,
        readState: () -> ComposePlaybackState?,
        readProgress: () -> PlaybackProgress?,
    ) {
        if (started) return
        started = true
        val app = context.applicationContext

        // Touch the host before the watch: its state initializes lazily, and
        // one first created inside the watch's read snapshot crashes it.
        PlaybackHost.generation.value

        // Adopt the stored link before the first track so a linked install
        // shows its card from the first play, not from the second.
        RichPresenceLink.retarget(app, PresenceLinkStore.linked(app)?.token)

        RichPresenceLink.adoptCurrentTrack {
            val progress = readProgress()
            trackFrom(cardInputs(readState(), progress), progress?.positionMs ?: 0L)
        }

        // One watch at a time: a new bridge (generation bump) retires the
        // watch on the old one so no two flows ever publish in parallel.
        var watchJob: kotlinx.coroutines.Job? = null
        scope.launch {
            snapshotFlow { PlaybackHost.generation.value }
                .collect { generation ->
                    watchJob?.cancel()
                    watchJob = watchBridge(app, readState, readProgress)
                    log.i("watch: generation=$generation " +
                            "bridge=${PlaybackHost.bridge != null} " +
                            "observing=${PlaybackHost.bridge?.state?.title?.take(24) ?: "-"}")
                }
        }
    }

    /**
     * Observes the live bridge's card inputs — track, play state, rate — and
     * publishes whenever one of them changes. The position is deliberately
     * not among the observed keys: it ticks every second and a push per tick
     * is far past what the service accepts; it is read fresh at publish time
     * so the timestamps stay correct anyway.
     */
    private fun watchBridge(
        app: Context,
        readState: () -> ComposePlaybackState?,
        readProgress: () -> PlaybackProgress?,
    ): kotlinx.coroutines.Job = scope.launch {
            launch { watchSeeks(app, readState, readProgress) }
            snapshotFlow { cardInputs(readState(), readProgress()) }
                .conflate()
                .collect { inputs ->
                    log.i("watch: inputs " + (inputs?.let {
                        "'${it.title.take(24)}' by '${it.artist.take(20)}' " +
                                "playing=${it.isPlaying} rate=${it.rate}"
                    } ?: "none"))
                    if (inputs == null) return@collect
                    if (PresenceLinkStore.linked(app) == null) return@collect

                    // Read outside the observed keys: the position is an
                    // input to the timestamps, not something the card shows
                    // on its own, so it must not be what re-triggers a push.
                    val progress = readProgress()
                    val track = trackFrom(inputs, progress?.positionMs ?: 0L)
                    if (track == null) {
                        RichPresenceLink.quiet(app)
                        return@collect
                    }
                    RichPresenceLink.publish(context = app, track = track)
                }
    }


    /**
     * Watches the position for jumps playback cannot explain, and republishes
     * the card when one lands.
     *
     * The card's countdown is extrapolated by the service from the timestamps
     * of the last push, so a seek leaves it describing a moment the song is
     * no longer at. The position ticks every second, which is why the main
     * watch refuses to observe it; this flow can afford to, because it only
     * publishes when the position moved further than the wall clock since the
     * last sample can account for — a scrub, not a tick.
     */
    private suspend fun watchSeeks(
        app: Context,
        readState: () -> ComposePlaybackState?,
        readProgress: () -> PlaybackProgress?,
    ) {
        var lastPositionMs = -1L
        var lastAtMs = 0L
        var lastUri = ""
        snapshotFlow {
            val state = readState()
            val progress = readProgress()
            if (state == null) null else SeekSample(
                uri = state.trackUri,
                playing = state.isPlaying && !state.isBuffering,
                positionMs = progress?.positionMs ?: 0L,
            )
        }
            .conflate()
            .collect { sample ->
                if (sample == null) {
                    lastPositionMs = -1L
                    return@collect
                }
                val now = android.os.SystemClock.elapsedRealtime()
                val jumped = lastPositionMs >= 0L && sample.uri == lastUri && sample.playing &&
                        kotlin.math.abs(sample.positionMs - lastPositionMs) >
                        SEEK_SLACK_MS + (now - lastAtMs)
                lastPositionMs = sample.positionMs
                lastAtMs = now
                lastUri = sample.uri
                if (!jumped) return@collect
                if (PresenceLinkStore.linked(app) == null) return@collect
                if (sample.uri.startsWith("spotify:episode:")) return@collect
                log.i("watch: seek to ${sample.positionMs}ms, republishing")
                val track = trackFrom(cardInputs(readState(), readProgress()), sample.positionMs)
                    ?: return@collect
                RichPresenceLink.publish(context = app, track = track)
            }
    }

    /** Position slack below which movement is playback, not a seek. */
    private const val SEEK_SLACK_MS = 3_000L

    private fun cardInputs(
        state: ComposePlaybackState?,
        progress: PlaybackProgress?,
    ): CardInputs? {
        if (state == null) return null
        return CardInputs(
            title = state.title,
            artist = state.artist,
            trackUri = state.trackUri,
            coverUrl = state.coverUrl,
            isPlaying = state.isPlaying && !state.isBuffering,
            rate = state.playbackSpeed,
            durationMs = progress?.durationMs ?: 0L,
        )
    }

    private fun trackFrom(
        inputs: CardInputs?,
        positionMs: Long,
    ): PresenceTrack? {
        if (inputs == null) return null
        if (!inputs.isPlaying || inputs.title.isBlank() || inputs.artist.isBlank()) return null
        if (inputs.trackUri.startsWith("spotify:episode:")) return null
        return PresenceTrack(
            title = inputs.title,
            artist = inputs.artist,
            artworkUrl = inputs.coverUrl.takeIf { it.isNotBlank() },
            openUrl = inputs.trackUri
                .takeIf { it.startsWith("spotify:track:") }
                ?.removePrefix("spotify:track:")
                ?.takeIf { it.isNotBlank() }
                ?.let { OPEN_URL + it },
            positionMs = positionMs,
            durationMs = inputs.durationMs,
            rate = inputs.rate,
        )
    }

    /** One sample of the seek watch: what it needs, nothing more. */
    private data class SeekSample(
        val uri: String,
        val playing: Boolean,
        val positionMs: Long,
    )

    /** The inputs the card shows; anything else changing is not a republish. */
    private data class CardInputs(
        val title: String,
        val artist: String,
        val trackUri: String,
        val coverUrl: String,
        val isPlaying: Boolean,
        val rate: Float,
        val durationMs: Long,
    )
}
