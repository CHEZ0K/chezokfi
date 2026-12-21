package com.quackify.app.lastfm

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class LastFmTrack(
    val identity: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L
)

class LastFmPlaybackScrobbler(
    context: Context,
    private val api: LastFmApiClient,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext

    private var activeIdentity: String? = null
    private var startedAtSeconds = 0L
    private var nowPlayingSent = false
    private var scrobbleSent = false
    private var lastPositionMs = 0L
    private var failures = 0
    private var retryAtElapsedMs = 0L

    fun onPlaybackUpdate(
        track: LastFmTrack?,
        isPlaying: Boolean,
        positionMs: Long,
        sessionKey: String?
    ) {
        if (track == null || track.identity.isBlank() ||
            track.title.isBlank() || track.artist.isBlank()
        ) {
            reset()
            return
        }

        val settings = LastFmSettings.load(appContext)

        if (!settings.scrobblingEnabled) {
            reset()
            return
        }

        if (activeIdentity != track.identity) {
            activeIdentity = track.identity
            startedAtSeconds = 0L
            nowPlayingSent = false
            scrobbleSent = false
        } else if (scrobbleSent && positionMs < REPLAY_START_MS &&
            lastPositionMs - positionMs > REPLAY_REWIND_MS
        ) {
            startedAtSeconds = 0L
            nowPlayingSent = false
            scrobbleSent = false
        }
        lastPositionMs = positionMs

        if (!isPlaying || sessionKey.isNullOrBlank()) return

        if (startedAtSeconds == 0L) {
            startedAtSeconds = System.currentTimeMillis() / 1000L
        }
        if (android.os.SystemClock.elapsedRealtime() < retryAtElapsedMs) return

        val identity = track.identity
        val baseParameters = mutableMapOf(
            "sk" to sessionKey,
            "track" to track.title,
            "artist" to track.artist
        )

        track.album?.takeIf { it.isNotBlank() }?.let {
            baseParameters["album"] = it
        }

        if (track.durationMs > 0L) {
            baseParameters["duration"] =
                (track.durationMs / 1000L).toString()
        }

        if (settings.nowPlayingEnabled && !nowPlayingSent) {
            nowPlayingSent = true
            scope.launch {
                try {
                    api.call("track.updateNowPlaying", baseParameters)
                    failures = 0
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (activeIdentity == identity) {
                        nowPlayingSent = false
                    }
                    backOff()
                }
            }
        }

        if (scrobbleSent ||
            track.durationMs < settings.minimumTrackDurationMs ||
            track.durationMs <= 0L
        ) return

        val percentageThreshold =
            track.durationMs * settings.thresholdPercent / 100L

        val threshold = minOf(
            percentageThreshold,
            settings.maximumScrobbleTimeMs
        )

        if (positionMs < threshold) return

        scrobbleSent = true

        val scrobbleParameters = baseParameters.toMutableMap().apply {
            put("timestamp", startedAtSeconds.toString())
        }

        scope.launch {
            try {
                api.call("track.scrobble", scrobbleParameters)
                failures = 0
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (activeIdentity == identity) {
                    scrobbleSent = false
                }
                backOff()
            }
        }
    }

    private fun backOff() {
        failures = (failures + 1).coerceAtMost(8)
        val delayMs = (RETRY_FIRST_MS shl (failures - 1)).coerceAtMost(RETRY_MAX_MS)
        retryAtElapsedMs = android.os.SystemClock.elapsedRealtime() + delayMs
    }

    fun reset() {
        activeIdentity = null
        startedAtSeconds = 0L
        nowPlayingSent = false
        scrobbleSent = false
        lastPositionMs = 0L
    }

    private companion object {
        const val RETRY_FIRST_MS = 15_000L
        const val RETRY_MAX_MS = 10 * 60_000L
        const val REPLAY_START_MS = 5_000L
        const val REPLAY_REWIND_MS = 30_000L
    }
}
