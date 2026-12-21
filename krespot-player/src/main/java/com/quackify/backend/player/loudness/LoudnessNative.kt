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

import com.quackify.backend.core.log.Logs

private val log = Logs.of(Logs.Module.PLAYER)

/**
 * The JNI face of the native loudness core. The measurement streams: a
 * [Session] opens with the sample rate and the channel count, the
 * interleaved decoded PCM walks through in chunks as it arrives, and the
 * closing call returns the integrated loudness and the true peak with
 * the status riding first. Nothing here shares code or state with the
 * automix engine — the decibel answers the limiter trusts come from this
 * library alone.
 */
internal object LoudnessNative {

    data class Measure(
        val status: Int,
        val lufs: Double,
        val truePeakDb: Double,
        val blocks: Long,
    ) {
        fun ok(): Boolean = status == STATUS_OK
        fun silent(): Boolean = status == STATUS_SILENT
    }

    const val STATUS_OK = 0
    const val STATUS_SILENT = 4

    @Volatile
    private var available: Boolean? = null

    fun available(): Boolean = available ?: run {
        val loaded = runCatching { System.loadLibrary("loudnessnative") }
            .onFailure { error -> log.w("loudness native unavailable: ${error.message}") }
            .isSuccess
        available = loaded
        loaded
    }

    /**
     * Opens one window's measurement, or null when the arguments never
     * reached the core — a dead rate, a dead channel count, a missing
     * library — which the caller reads as "nothing to say", never as a
     * failure to surface.
     */
    fun open(sampleRate: Int, channels: Int): Session? {
        if (!available()) return null
        if (sampleRate <= 0 || channels <= 0) return null
        return runCatching { beginMeasurement(sampleRate, channels) }
            .onFailure { error -> log.w("loudness native call failed: ${error.message}") }
            .getOrNull()?.takeIf { it != 0L }?.let { handle -> Session(handle) }
    }

    /**
     * The window's own streaming handle: the PCM of every channel rides
     * interleaved through [feed] in whole frames, and [finish] settles
     * the answer and closes the state. A walk abandoned before the end
     * must call [abandon] — the state holds buffers the native side
     * would otherwise leak.
     */
    internal class Session(private var handle: Long) {

        /** Feeds one chunk of interleaved PCM; false means the core refused it. */
        fun feed(chunk: FloatArray): Boolean {
            if (handle == 0L) return false
            if (chunk.isEmpty()) return true
            return runCatching { chunkMeasurement(handle, chunk) }
                .onFailure { error -> log.w("loudness native call failed: ${error.message}") }
                .getOrDefault(1) == 0
        }

        /**
         * The window's answer, or null when nothing was measured. The
         * call owns the state: after it returns the handle is spent, on
         * success and on refusal alike.
         */
        fun finish(): Measure? {
            if (handle == 0L) return null
            // The handle is spent before the JNI hop: a refusal or a
            // JVM-side failure in the call cannot leave a half-dead
            // pointer behind for a second finish or abandon to trip on.
            val spent = handle
            handle = 0L
            return runCatching { finishMeasurement(spent) }
                .onFailure { error -> log.w("loudness native call failed: ${error.message}") }
                .getOrNull()
                ?.takeIf { packed -> packed.size == MEASURE_DOUBLES }
                ?.let { packed ->
                    Measure(
                        status = packed[0].toInt(),
                        lufs = packed[1],
                        truePeakDb = packed[2],
                        blocks = packed[3].toLong(),
                    )
                }
        }

        /** The escape hatch for a measurement abandoned mid-stream. */
        fun abandon() {
            val spent = handle
            handle = 0L
            if (spent == 0L) return
            runCatching { discard(spent) }
        }
    }

    private external fun beginMeasurement(sampleRate: Int, channels: Int): Long

    private external fun chunkMeasurement(handle: Long, pcm: FloatArray): Int

    private external fun finishMeasurement(handle: Long): DoubleArray?

    private external fun discard(handle: Long)

    private const val MEASURE_DOUBLES = 4
}
