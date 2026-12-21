package com.quackify.compose.downloads

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.quackify.compose.R
import com.quackify.compose.downloads.TrackDownloads.LocalFileEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object LocalFilesPlayer {

    private const val LOG_TAG = "Quackify"

    data class Now(
        val uri: String,
        val title: String,
        val artist: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var engine: ExoPlayer? = null
    private var tickerJob: Job? = null
    private var queue: List<LocalFileEntry> = emptyList()
    private val current = MutableStateFlow<Now?>(null)
    private val playing = MutableStateFlow(false)
    private val position = MutableStateFlow(0L)
    private val duration = MutableStateFlow(0L)
    private val failure = MutableStateFlow<String?>(null)

    /** Application context kept for resolving the failure message when the
     *  failure comes from the player's own listener, which carries none. */
    private var appContext: Context? = null

    val now: StateFlow<Now?> = current.asStateFlow()
    val isPlaying: StateFlow<Boolean> = playing.asStateFlow()
    val positionMs: StateFlow<Long> = position.asStateFlow()
    val durationMs: StateFlow<Long> = duration.asStateFlow()

    /** The last playback failure as a user-readable message; null while the
     *  player is healthy. The screen toasts it and calls [consumeError]. */
    val error: StateFlow<String?> = failure.asStateFlow()

    fun consumeError() {
        failure.value = null
    }

    fun play(context: Context, entries: List<LocalFileEntry>, startIndex: Int) {
        val tapped = entries.getOrNull(startIndex)
        if (entries.isEmpty() || tapped == null) return
        val playable = entries.mapNotNull { entry ->
            mediaItemOf(context, entry)?.let { entry to it }
        }
        // The tapped row must stay the row that plays: rows that cannot be
        // played would otherwise shift the queue under the tapped index and
        // land a neighbouring track in its place.
        val startInPlayable = playable.indexOfFirst { it.first.uri == tapped.uri }
        if (startInPlayable < 0) {
            fail(context, "row ${tapped.uri} has no playable source")
            return
        }
        // A stream the resolver no longer opens — an imported grant the
        // provider took back, a moved file — used to die inside ExoPlayer
        // with nobody listening, and the tap read as dead. Opening it here
        // turns the same dead end into a message the row can answer with.
        if (!TrackDownloads.entryOpens(context, tapped)) {
            fail(context, "row ${tapped.uri} no longer opens its source")
            return
        }
        val app = context.applicationContext
        appContext = app
        val player = engine ?: buildEngine(app).also { engine = it }
        queue = playable.map { it.first }
        player.clearMediaItems()
        player.setMediaItems(
            playable.map { it.second },
            startInPlayable,
            0L,
        )
        player.prepare()
        player.play()
        publishTrack(player.currentMediaItemIndex)
    }

    fun togglePlayPause() {
        val player = engine ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun fail(context: Context, reason: String) {
        val message = context.getString(R.string.local_file_play_failed)
        failure.value = message
        // The toast tells the reader what to do; the logcat carries the
        // reason a tap went nowhere, where nothing appeared at all before.
        Log.e(LOG_TAG, "Local file playback refused: $reason")
    }

    private fun buildEngine(context: Context): ExoPlayer {
        val player = ExoPlayer.Builder(context).build()
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true,
        )
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                publishTrack(engine?.currentMediaItemIndex ?: 0)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing.value = isPlaying
                tickerJob?.cancel()
                tickerJob = null
                if (isPlaying) {
                    tickerJob = scope.launch {
                        while (isActive) {
                            val player = engine
                            if (player != null && player.isPlaying) {
                                position.value = player.currentPosition.coerceAtLeast(0L)
                                duration.value = player.duration.takeIf { it > 0 } ?: 0L
                            }
                            delay(500)
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val player = engine ?: return
                duration.value = player.duration.takeIf { it > 0 } ?: 0L
            }

            override fun onPlayerError(error: PlaybackException) {
                // Nothing here ever reached the surface before: prepare-time
                // failures (a revoked grant, a codec with nothing to read)
                // only stopped the player, silently. The log carries the
                // whole story; the toast tells the reader what to do.
                Log.e(LOG_TAG, "Local file playback error ${error.errorCodeName}", error)
                failure.value = appContext?.getString(R.string.local_file_play_failed)
            }
        })
        return player
    }

    private fun publishTrack(index: Int) {
        val entry = queue.getOrNull(index) ?: return
        current.value = Now(
            uri = entry.uri,
            title = entry.title,
            artist = entry.artist,
        )
    }

    private fun mediaItemOf(context: Context, entry: LocalFileEntry): MediaItem? {
        val source = TrackDownloads.playableSource(context, entry) ?: return null
        return runCatching { MediaItem.fromUri(source) }.getOrNull()
    }
}
