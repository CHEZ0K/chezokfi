/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     |_|
 *                     |_|
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.player.loudness

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching
import com.quackify.backend.player.AudioSource
import com.quackify.backend.player.Cut
import com.quackify.backend.player.DrmLevel
import com.quackify.backend.player.LicenseGate
import com.quackify.backend.player.LicenseStore
import com.quackify.backend.player.OfflineLicence
import com.quackify.backend.player.RoutedSources
import com.quackify.backend.player.AudioDrmCallback
import com.quackify.backend.player.LicenseEndpoint
import com.quackify.backend.player.YtStreamTable
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

private val log = Logs.of(Logs.Module.PLAYER)

/**
 * Measures one cut's loudness on the device: a hidden muted player
 * decodes the cut through the normal DRM pipeline while a pass-through
 * audio processor taps the decoded PCM - every channel of every frame,
 * interleaved, at its own sample rate - and the native core streams it in
 * chunks, never holding more than a chunk of the track in flight. The
 * whole track is the window when the budget allows it; a long track on
 * a slow decode falls back to a 60-second middle window and the answer
 * is flagged partial. A generation counter cancels the walk the moment
 * the caller moves on.
 */
internal class LoudnessAnalyzer(private val context: Context) {

    private val mutex = Mutex()

    private val generation = java.util.concurrent.atomic.AtomicLong(0L)

    private val main = Handler(Looper.getMainLooper())

    private var sourceFactory: DefaultMediaSourceFactory? = null

    private var player: ExoPlayer? = null

    private val tap = LoudnessTap()

    fun interrupt() {
        generation.incrementAndGet()
        main.post { runSuspendCatching { player?.stop() } }
    }

    /**
     * The cut's loudness, or null when nothing was measured: a track
     * under [MIN_TRACK_SECONDS] stays unmeasured, a refused decode
     * answers null, and a fully silent window answers an entry with a
     * floor loudness so it is never measured twice.
     */
    suspend fun analyze(
        cut: Cut,
        durationMs: Long,
        budgetMs: Long,
        stillWanted: () -> Boolean,
    ): LoudnessEntry? {
        if (durationMs < MIN_TRACK_SECONDS * 1000L) return null
        if (budgetMs < MIN_BUDGET_MS) return null
        if (!stillWanted()) return null
        val partial = durationMs > FULL_WINDOW_LIMIT_MS
        val token = generation.get()
        val durationSec = durationMs / 1000.0
        val windowSec = if (partial) PARTIAL_WINDOW_SECONDS else durationSec
        val fromSec = if (partial) (durationSec - PARTIAL_WINDOW_SECONDS) / 2.0 else 0.0
        val startedAt = SystemClock.elapsedRealtime()
        var session: LoudnessNative.Session? = null
        var settled = false
        try {
            val decoded = mutex.withLock {
                decodeChunked(cut, fromSec, windowSec, budgetMs, token, stillWanted) { chunk, rate, channels ->
                    val live = session
                        ?: LoudnessNative.open(rate, channels)?.also { session = it }
                        ?: return@decodeChunked false
                    live.feed(chunk)
                }
            }
            if (!decoded) return null
            if (!stillWanted()) return null
            settled = true
            val measured = session?.finish()
            val entry = when {
                measured == null -> null
                measured.ok() -> LoudnessEntry(
                    lufs = measured.lufs,
                    truePeakDb = measured.truePeakDb,
                    partial = partial,
                    measuredAt = System.currentTimeMillis(),
                )
                measured.silent() -> LoudnessEntry(
                    lufs = SILENT_LUFS,
                    truePeakDb = SILENT_TP_DB,
                    partial = partial,
                    measuredAt = System.currentTimeMillis(),
                )
                else -> null
            } ?: return null
            log.i(
                "loudness: '${cut.uri.takeLast(12)}' measured ${"%.1f".format(entry.lufs)} LUFS " +
                    "tp=${"%.1f".format(entry.truePeakDb)} dBTP partial=${entry.partial} " +
                    "in ${SystemClock.elapsedRealtime() - startedAt}ms"
            )
            return entry
        } finally {
            if (!settled) session?.abandon()
        }
    }

    private suspend fun decodeChunked(
        cut: Cut,
        fromSec: Double,
        windowSec: Double,
        budgetMs: Long,
        token: Long,
        stillWanted: () -> Boolean,
        onChunk: (FloatArray, Int, Int) -> Boolean,
    ): Boolean = withContext(Dispatchers.Main) {
        if (token != generation.get() || !stillWanted()) return@withContext false
        val p = ensurePlayer()
        val item = when (cut) {
            is Cut.Catalogue -> {
                if (LicenseGate.cooling()) {
                    log.i("loudness: skipped for '${cut.uri.takeLast(12)}', the licence endpoint is cooling down")
                    return@withContext false
                }
                val keySetId = runSuspendCatching { offlineKeySetFor(cut.source) }.getOrNull()
                MediaItem.Builder()
                    .setMediaId(cut.uri)
                    .setUri(Uri.parse(cut.source.url))
                    .setCustomCacheKey(cut.uri)
                    .apply {
                        if (cut.source.seektable.pssh.isNotBlank()) {
                            setDrmConfiguration(
                                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                                    .setForceSessionsForAudioAndVideoTracks(true)
                                    .apply { if (keySetId != null) setKeySetId(keySetId) }
                                    .build(),
                            )
                        }
                    }
                    .build()
            }
            is Cut.Alternate -> {
                val stream = YtStreamTable.of(cut.cacheKey)
                if (stream == null) {
                    log.w("loudness: the alternate for '${cut.uri.takeLast(12)}' left the table, no window")
                    return@withContext false
                }
                MediaItem.Builder()
                    .setMediaId(cut.uri)
                    .setUri(Uri.parse(stream.url))
                    .setCustomCacheKey(cut.cacheKey)
                    .build()
            }
            is Cut.Local -> {
                // A local file needs no licence and no table: the plain url
                // reads straight through the factory, and the window
                // measures like any other cut's.
                MediaItem.Builder()
                    .setMediaId(cut.uri)
                    .setUri(Uri.parse(cut.url))
                    .setCustomCacheKey(cut.cacheKey)
                    .build()
            }
        }
        tap.start()
        try {
            p.setMediaSource(ensureFactory().createMediaSource(item))
            p.prepare()
            p.seekTo((fromSec * 1000.0).toLong())
            p.volume = 0f
            p.playbackParameters = PlaybackParameters(DECODE_SPEED)
            p.playWhenReady = true
            val deadline = SystemClock.elapsedRealtime() + budgetMs
            while (SystemClock.elapsedRealtime() < deadline) {
                if (token != generation.get() || !stillWanted()) return@withContext false
                val rate = tap.sessionRate
                val channels = tap.sessionChannels
                val collected = tap.collected()
                val error = p.playerError
                when {
                    error != null -> {
                        log.w("loudness decode failed for '${cut.uri.takeLast(12)}': ${error.errorCodeName}")
                        return@withContext false
                    }
                    rate > 0 && channels > 0 && collected >= CHUNK_SECONDS * rate -> {
                        if (!onChunk(tap.drain(), rate, channels)) return@withContext false
                    }
                    p.playbackState == Player.STATE_ENDED -> {
                        if (rate > 0 && channels > 0 && collected > 0) {
                            if (!onChunk(tap.drain(), rate, channels)) return@withContext false
                        }
                        return@withContext true
                    }
                    p.playbackState == Player.STATE_IDLE && collected == 0 -> {
                        log.w("loudness decode never started for '${cut.uri.takeLast(12)}'")
                        return@withContext false
                    }
                }
                delay(POLL_MS.milliseconds)
            }
            log.w("loudness decode timed out for '${cut.uri.takeLast(12)}'")
            false
        } finally {
            runSuspendCatching {
                p.playWhenReady = false
                p.stop()
                p.clearMediaItems()
            }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val factory = ensureFactory()
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(tap))
                .build()
        }
        val built = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(factory)
            .build()
        player = built
        log.i("loudness player built")
        return built
    }

    private fun ensureFactory(): DefaultMediaSourceFactory {
        sourceFactory?.let { return it }
        val factory = DefaultMediaSourceFactory(RoutedSources(context))
        val manager = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, DrmLevel.provider())
            .setMultiSession(true)
            .setSessionKeepaliveMs(600_000)
            .build(AudioDrmCallback(context) { LicenseEndpoint.of(context) })
        factory.setDrmSessionManagerProvider(DrmSessionManagerProvider { manager })
        sourceFactory = factory
        return factory
    }

    private suspend fun offlineKeySetFor(source: AudioSource): ByteArray? {
        if (source.seektable.pssh.isBlank()) return null
        LicenseStore.keySetIdFor(context, source.fileId)?.let { return it }
        return OfflineLicence.acquire(context, source)
    }

    private companion object {
        const val MIN_TRACK_SECONDS = 30.0
        const val MIN_BUDGET_MS = 8_000L
        /* The whole track is the window only under a minute — a full
         * decode of anything longer kept the correction away from the
         * listener for most of a minute on real networks, which read as
         * "the feature does nothing". Above the limit a middle window
         * answers instead: twenty seconds around the middle carries the
         * track's level closely enough to steer a volume correction,
         * and it decodes in a fraction of the time. */
        const val FULL_WINDOW_LIMIT_MS = 60_000L
        const val PARTIAL_WINDOW_SECONDS = 20.0
        const val CHUNK_SECONDS = 10.0
        /* A muted decode has nothing to render well; four times realtime
         * empties even the partial window in five wall seconds without
         * stressing the codecs, and the tap still measures every frame
         * at the session's own rate. */
        const val DECODE_SPEED = 4f
        const val POLL_MS = 200L
    }
}

/**
 * Pass-through sink processor that keeps an interleaved copy of every
 * decoded frame - all of its channels, at the session's own rate - the
 * loudness answer depends on each channel's own weighting, so nothing
 * is folded, decimated or dropped here. Runs on the audio thread; the
 * polling reader only ever touches the volatile counters and the
 * swapped-out drains.
 */
private class LoudnessTap : BaseAudioProcessor() {

    private val lock = Any()

    private var buffer = FloatArray(0)

    private var count = 0

    private var channels = 0

    private var encoding = 0

    @Volatile
    var sessionRate = 0
        private set

    @Volatile
    var sessionChannels = 0
        private set

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        channels = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        sessionRate = inputAudioFormat.sampleRate
        sessionChannels = channels
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (channels > 0 && sessionRate > 0) {
            tap(inputBuffer)
        }
        if (inputBuffer.hasRemaining()) {
            replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
        }
    }

    private fun tap(input: ByteBuffer) {
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frameBytes = bytesPerSample * channels
        val frames = input.remaining() / frameBytes
        if (frames <= 0) return
        val base = input.position()
        synchronized(lock) {
            for (frame in 0 until frames) {
                val offset = base + frame * frameBytes
                for (channel in 0 until channels) {
                    val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                        input.getFloat(offset + channel * 4)
                    } else {
                        input.getShort(offset + channel * 2) / 32768f
                    }
                    if (count >= buffer.size) {
                        buffer = buffer.copyOf(maxOf(buffer.size * 2, count + 8192))
                    }
                    buffer[count++] = sample
                }
            }
        }
    }

    fun start() {
        synchronized(lock) {
            buffer = FloatArray(CHUNK_SECONDS_ESTIMATE)
            count = 0
        }
    }

    /** How many whole frames sit in the tap right now. */
    fun collected(): Int = synchronized(lock) { if (channels > 0) count / channels else 0 }

    fun drain(): FloatArray = synchronized(lock) {
        val chunk = buffer.copyOf(count)
        count = 0
        chunk
    }

    private companion object {
        /* Two seconds of interleaved stereo, the size a chunk starts at. */
        const val CHUNK_SECONDS_ESTIMATE = 2 * 48000 * 2
    }
}
