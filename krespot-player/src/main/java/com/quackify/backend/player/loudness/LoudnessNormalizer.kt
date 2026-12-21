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
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.AppPrefs
import com.quackify.backend.core.util.runSuspendCatching
import com.quackify.backend.player.Cut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min

private val log = Logs.of(Logs.Module.PLAYER)

private const val CLIENT_STORE = "quackify.client"
private const val ENABLED_PREF = "loudnessNormalizeEnabled"
private const val TARGET_PREF = "loudnessTargetLufs"

/** The default target, matching what the global players aim for. */
internal const val DEFAULT_TARGET_LUFS = -14.0

/** The choices the settings offer, in the order they are shown. */
internal val TARGET_CHOICES_LUFS = listOf(-11.0, -14.0, -17.0, -20.0)

/** A legacy target's equal on the current scale: the level the old choice
 * stood for keeps its name, at the number the scale now gives it. */
fun migrateLegacyTargetLufs(lufs: Double): Double = when (lufs) {
    -14.0 -> -11.0
    -16.0 -> -14.0
    -18.0 -> -17.0
    -23.0 -> -20.0
    else -> lufs
}

/** The ceiling the true-peak guard keeps the corrected track under. */
private const val PEAK_CEILING_DB = -1.0

/** How far a correction may push down or pull up, in decibels. */
private const val GAIN_FLOOR_DB = -24.0
private const val GAIN_CEILING_DB = 12.0

/** The loudness below which a track reads as silent and stays untouched. */
private const val SILENT_LUFS_FLOOR = -120.0

/** The default analysis budget: a twenty-second mid window at four-times
 *  realtime decodes in five wall seconds, and this leaves the licence
 *  round trip, the seek and a stalled network their own breathing room. */
internal const val ANALYSIS_BUDGET_MS = 40_000L

/** Whether a prepare resolved the correction now or left it to the background measurement. */
internal enum class LoudnessResolution { RESOLVED, MEASURING }

/**
 * The volume normalizer's orchestrator: the cache answers first, the
 * background analysis fills what the cache has never met, and the gain
 * it hands the caller already respects the true-peak ceiling. One
 * [prepare] per cut; the caller's still-wanted guard keeps a late
 * analysis from landing on whatever began after the cut it measured.
 */
internal class LoudnessNormalizer(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    private val analyzer = LoudnessAnalyzer(context)

    @Volatile
    private var running: Job? = null

    /**
     * Whether the feature is on at all. The kill switch lives in the
     * settings so a field problem can be turned off without a release:
     * with it off every cut rides at unity and nothing is measured.
     */
    fun enabled(): Boolean =
        AppPrefs.getBoolean(context, CLIENT_STORE, ENABLED_PREF, true)

    fun targetLufs(): Double {
        val raw = runCatching {
            AppPrefs.prefs(context, CLIENT_STORE)
                .getString(TARGET_PREF, DEFAULT_TARGET_LUFS.toString())?.toDoubleOrNull()
        }.getOrNull()
        return raw?.takeIf { it.isFinite() }?.let(::migrateLegacyTargetLufs) ?: DEFAULT_TARGET_LUFS
    }

    /**
     * The cut's correction in decibels. A cache hit answers now; a miss
     * hands unity first and the background analysis delivers the real
     * correction while the caller still holds the cut.
     */
    fun prepare(
        cut: Cut,
        durationMs: Long,
        stillWanted: () -> Boolean,
        budgetMs: Long = ANALYSIS_BUDGET_MS,
        onGain: (Double) -> Unit,
    ): LoudnessResolution {
        // Whatever this call resolves to — a disabled feature or a cache
        // hit included — the previous measurement is over: the hidden decode
        // would otherwise keep burning the licence and the wire on a window
        // nobody waits for anymore, and a skipped track's decode could even
        // re-trigger the rate limit.
        running?.cancel()
        analyzer.interrupt()
        if (!enabled()) {
            onGain(0.0)
            return LoudnessResolution.RESOLVED
        }
        val key = cut.cacheKey
        val cached = LoudnessCache.get(context, key)
        if (cached != null) {
            onGain(gainDb(cached, targetLufs()))
            return LoudnessResolution.RESOLVED
        }
        onGain(0.0)
        running = scope.launch(Dispatchers.IO) {
            val stillCurrent = { stillWanted() && LoudnessCache.get(context, key) == null }
            // runSuspendCatching keeps a cancellation a cancellation:
            // the plain runCatching used to log every skip as a failure.
            val entry = runSuspendCatching {
                analyzer.analyze(cut, durationMs, budgetMs, stillCurrent)
            }.onFailure { error ->
                log.w("loudness: the measurement of '${cut.uri.takeLast(12)}' failed: ${error.message}")
            }.getOrNull() ?: return@launch
            LoudnessCache.put(context, key, entry)
            if (stillWanted()) {
                onGain(gainDb(entry, targetLufs()))
            }
        }
        return LoudnessResolution.MEASURING
    }

    fun cancel() {
        running?.cancel()
        analyzer.interrupt()
    }

    /**
     * The policy: bring the track to the target, clamp the correction,
     * then pull it back under the true-peak ceiling. A silent track
     * answers unity by never carrying a usable loudness here.
     */
    internal fun gainDb(entry: LoudnessEntry, targetLufs: Double): Double {
        if (entry.lufs <= SILENT_LUFS_FLOOR) return 0.0
        var gain = (targetLufs - entry.lufs).coerceIn(GAIN_FLOOR_DB, GAIN_CEILING_DB)
        if (entry.truePeakDb + gain > PEAK_CEILING_DB) {
            gain = min(gain, PEAK_CEILING_DB - entry.truePeakDb)
        }
        return gain.coerceIn(GAIN_FLOOR_DB, GAIN_CEILING_DB)
    }
}
