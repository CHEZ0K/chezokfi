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

package com.quackify.backend.player

import com.quackify.backend.core.log.Logs

private val log = Logs.of(Logs.Module.PLAYER)

/**
 * The JNI face of the native analysis engine: one call per decoded window,
 * the whole window handed over in a single pass. The library carries the
 * arena, the vendored kissfft and the NEON kernels, and the native beat core
 * answers the beat grid, the energy curves and both silence measurements in
 * one call. [probe] stays as the light foundation probe; windows that want
 * the grid go through [analyze]; short head windows take [measureSilence].
 */
internal object AutomixNative {

    data class WindowProbe(
        val status: Int,
        val frames: Long,
        val sampleRate: Int,
        val startOffsetSeconds: Double,
        val rms: Double,
        val peak: Double,
        val peakDb: Double,
        val dominantHz: Double,
        val energyBlocks: Long,
        val energyMean: Double,
        val arenaBytes: Double,
    ) {
        fun ok(): Boolean = status == 0
    }

    data class WindowAnalysis(
        val status: Int,
        val bpm: Double,
        val confidence: Double,
        val beatStarts: DoubleArray,
        val barStarts: DoubleArray,
        val beatsPerBar: Int,
        val energyQuarter: DoubleArray,
        val energyBar: DoubleArray,
        val headSilenceSec: Double,
        val tailSilenceSec: Double,
        val phrases: DoubleArray,
        val keyIndex: Int,
        val keyConfidence: Double,
        val vocalPerBar: DoubleArray,
        val onsetPerBeat: DoubleArray,
        val sectionStarts: DoubleArray,
        val sectionLabels: IntArray,
        val lufs: Double,
        val truePeakDb: Double,
        val stageMs: DoubleArray,
        val packedSource: DoubleArray,
    ) {
        fun gridUsable(): Boolean = status == 0 && beatStarts.size >= 2 && bpm > 0.0
    }

    data class PointPick(
        val outPointSec: Double,
        val inPointSec: Double,
        val score: Double,
    )

    data class WindowSilence(
        val headSilenceSec: Double,
        val tailSilenceSec: Double,
    )

    const val FLAG_BEAT = 1
    const val FLAG_KEY = 2
    const val FLAG_SECTIONS = 4
    const val FLAG_VOCAL = 8
    const val FLAG_LOUDNESS = 16

    @Volatile
    private var available: Boolean? = null

    fun available(): Boolean = available ?: run {
        val loaded = runCatching { System.loadLibrary("automixnative") }
            .onFailure { error -> log.i("automix native unavailable: ${error.message}") }
            .isSuccess
        available = loaded
        loaded
    }

    /**
     * The window probe over a mono PCM window. Null means the arguments
     * never reached the core — a window shorter than a second, a dead
     * sample rate — which the caller treats as "nothing to say", never as
     * an error to surface.
     */
    fun probe(
        pcm: FloatArray,
        sampleRate: Int,
        startOffsetSeconds: Double,
        flags: Int = 0,
    ): WindowProbe? {
        if (!available()) return null
        if (pcm.size < sampleRate || sampleRate <= 0) return null
        val packed = runCatching {
            automixProbe(pcm, sampleRate, startOffsetSeconds, flags)
        }.onFailure { error -> log.w("automix native probe failed: ${error.message}") }.getOrNull()
            ?: return null
        if (packed.size != PROBE_FLOATS) return null
        return WindowProbe(
            status = packed[0].toInt(),
            frames = packed[1].toLong(),
            sampleRate = packed[2].toInt(),
            startOffsetSeconds = packed[3].toDouble(),
            rms = packed[4].toDouble(),
            peak = packed[5].toDouble(),
            peakDb = packed[6].toDouble(),
            dominantHz = packed[7].toDouble(),
            energyBlocks = packed[8].toLong(),
            energyMean = packed[9].toDouble(),
            arenaBytes = packed[10].toDouble(),
        )
    }

    /**
     * The full native analysis of one window: the beat grid, the energy curves
     * and both silence measurements cross the bridge in a single call. Null
     * means the arguments never reached the core; a returned analysis with
     * [WindowAnalysis.gridUsable] false carries only the measurements.
     */
    fun analyze(
        pcm: FloatArray,
        sampleRate: Int,
        startOffsetSeconds: Double,
        trackDurationSeconds: Double,
        flags: Int,
    ): WindowAnalysis? {
        if (!available()) return null
        if (sampleRate <= 0 || pcm.size < sampleRate) return null
        val packed = runCatching {
            automixAnalyze(pcm, sampleRate, startOffsetSeconds, trackDurationSeconds, flags)
        }.onFailure { error -> log.w("automix native analysis failed: ${error.message}") }.getOrNull()
            ?: return null
        if (packed.size < ANALYSIS_HEADER_DOUBLES || packed[1].toInt() != ANALYSIS_HEADER_DOUBLES) {
            log.w("automix native analysis answered with a foreign layout")
            return null
        }
        val nBeats = packed[4].toInt()
        val nBars = packed[5].toInt()
        val nQuarter = packed[7].toInt()
        val nBarEnergy = packed[8].toInt()
        val nPhrases = packed[18].toInt()
        val nVocalBars = packed[19].toInt()
        val nOnsetBeats = packed[20].toInt()
        val nSections = packed[21].toInt()
        var cursor = ANALYSIS_HEADER_DOUBLES
        if (packed.size != cursor + nBeats + nBars + nQuarter + nBarEnergy +
            nPhrases + nVocalBars + nOnsetBeats + 2 * nSections
        ) return null
        fun take(count: Int): DoubleArray {
            val slice = packed.copyOfRange(cursor, cursor + count)
            cursor += count
            return slice
        }
        // The takes mirror the native packer's order exactly — beats, bars,
        // energy quarter, energy bar, phrases, vocal, onset, then the two
        // section arrays last. Taking the sections first used to shift every
        // curve by 2*nSections doubles whenever the sections toggle was on.
        return WindowAnalysis(
            status = packed[0].toInt(),
            bpm = packed[2],
            confidence = packed[3],
            beatStarts = take(nBeats),
            barStarts = take(nBars),
            beatsPerBar = packed[6].toInt(),
            energyQuarter = take(nQuarter),
            energyBar = take(nBarEnergy),
            headSilenceSec = packed[9],
            tailSilenceSec = packed[10],
            phrases = take(nPhrases),
            keyIndex = packed[16].toInt(),
            keyConfidence = packed[17],
            vocalPerBar = take(nVocalBars),
            onsetPerBeat = take(nOnsetBeats),
            sectionStarts = take(nSections),
            sectionLabels = take(nSections).map { it.toInt() }.toIntArray(),
            lufs = packed[22],
            truePeakDb = packed[23],
            stageMs = doubleArrayOf(
                packed[11], packed[12], packed[13], packed[14], packed[15],
                packed[24], packed[25], packed[26], packed[27],
            ),
            packedSource = packed,
        )
    }

    /**
     * The silence-only measurement for short head windows that never earn a
     * full grid: one call answers both sides with the full entry's thresholds.
     */
    fun measureSilence(
        pcm: FloatArray,
        sampleRate: Int,
        windowStartSeconds: Double,
        trackDurationSeconds: Double,
    ): WindowSilence? {
        if (!available()) return null
        if (sampleRate <= 0 || pcm.isEmpty()) return null
        val packed = runCatching {
            automixSilence(pcm, sampleRate, windowStartSeconds, trackDurationSeconds)
        }.onFailure { error -> log.w("automix native silence failed: ${error.message}") }.getOrNull()
            ?: return null
        if (packed.size != 3 || packed[0].toInt() != 0) return null
        return WindowSilence(packed[1], packed[2])
    }

    /**
     * The mix-point pick across two already-analyzed windows: the native core
     * enumerates the boundary candidates inside the blend window, scores every
     * out/in pair with the shared weights and answers the argmax. Null means
     * the arguments never reached the picker or it declined them; the caller
     * then plans without points, exactly as before this stage existed.
     */
    fun pickPoints(
        outPacked: DoubleArray,
        inPacked: DoubleArray,
        outDurationSec: Double,
        inDurationSec: Double,
        fadeSpanSec: Double,
        outSilenceSec: Double,
        inSilenceSec: Double,
    ): PointPick? {
        if (!available()) return null
        if (outPacked.size < ANALYSIS_HEADER_DOUBLES || inPacked.size < ANALYSIS_HEADER_DOUBLES) return null
        val picked = runCatching {
            automixPickPoints(
                outPacked,
                inPacked,
                outDurationSec,
                inDurationSec,
                fadeSpanSec,
                outSilenceSec,
                inSilenceSec,
            )
        }.onFailure { error -> log.w("automix native point pick failed: ${error.message}") }.getOrNull()
            ?: return null
        if (picked.size != 4 || picked[0].toInt() != 0) return null
        return PointPick(picked[1], picked[2], picked[3])
    }

    private external fun automixProbe(
        pcm: FloatArray,
        sampleRate: Int,
        startOffsetSeconds: Double,
        flags: Int,
    ): FloatArray

    private external fun automixAnalyze(
        pcm: FloatArray,
        sampleRate: Int,
        startOffsetSeconds: Double,
        trackDurationSeconds: Double,
        flags: Int,
    ): DoubleArray

    private external fun automixPickPoints(
        outPacked: DoubleArray,
        inPacked: DoubleArray,
        outDurationSeconds: Double,
        inDurationSeconds: Double,
        fadeSpanSeconds: Double,
        outSilenceSeconds: Double,
        inSilenceSeconds: Double,
    ): DoubleArray

    private external fun automixSilence(
        pcm: FloatArray,
        sampleRate: Int,
        windowStartSeconds: Double,
        trackDurationSeconds: Double,
    ): DoubleArray

    private const val PROBE_FLOATS = 11

    private const val ANALYSIS_HEADER_DOUBLES = 28
}
