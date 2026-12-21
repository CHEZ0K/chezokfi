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
import com.quackify.backend.core.store.AppPrefs
import com.quackify.backend.core.util.runSuspendCatching
import org.json.JSONObject
import kotlin.math.abs

private const val STORE = "quackify.loudness"
private const val KEY_INDEX = "loudness.keys"
private const val LIMIT = 200

/*
 * The cache's shape changed with the channel summation: the entries the
 * mono-downmix engine wrote read up to 6 LU low, so a reader of an old
 * entry would over-correct on the first play. Bumping the version
 * turns every v1 entry foreign, and the cut is measured again.
 */
private const val CACHE_VERSION = 2
private const val TTL_MS = 30L * 24L * 60L * 60L * 1000L

/** The floor a fully silent window's loudness is parked at. */
internal const val SILENT_LUFS = -1200.0

/** The true peak that rides a fully silent window's entry. */
internal const val SILENT_TP_DB = -1200.0

/**
 * One cut's measured loudness, versioned from the first day: the
 * integrated LUFS, the true peak, whether the window was a partial stand-in
 * for a full decode, and when the answer was taken. A reader that finds a
 * foreign version or an expired entry simply treats the cut as unmeasured.
 */
internal data class LoudnessEntry(
    val lufs: Double,
    val truePeakDb: Double,
    val partial: Boolean,
    val measuredAt: Long,
    val version: Int = CACHE_VERSION,
) {
    fun expired(now: Long): Boolean = now - measuredAt > TTL_MS
}

/**
 * The loudness shelf: per-cut answers under their own store — its name,
 * its limit and its lifecycle all sit apart from any other cache the
 * player keeps — bounded to [LIMIT] entries and refreshed on read.
 */
internal object LoudnessCache {

    fun get(context: Context, key: String): LoudnessEntry? {
        val raw = runSuspendCatching {
            AppPrefs.prefs(context, STORE).getString(key, null)
        }.getOrNull() ?: return null
        val entry = decode(raw) ?: return null
        if (entry.version != CACHE_VERSION) return null
        if (entry.expired(System.currentTimeMillis())) return null
        return entry
    }

    fun put(context: Context, key: String, entry: LoudnessEntry) {
        runSuspendCatching {
            val prefs = AppPrefs.prefs(context, STORE)
            val editor = prefs.edit()
                .putString(key, encode(entry))
            val keys = prefs.getString(KEY_INDEX, "").orEmpty()
                .split(',').filter { it.isNotBlank() }.toMutableList()
            keys.remove(key)
            keys.add(key)
            while (keys.size > LIMIT) {
                editor.remove(keys.removeAt(0))
            }
            editor.putString(KEY_INDEX, keys.joinToString(","))
            editor.apply()
        }
    }

    /**
     * Wipes the shelf: every measured cut answers unmeasured again, so the
     * next play re-reads the window. The store holds nothing else, so a
     * plain clear is the whole ask.
     */
    fun clear(context: Context) {
        runSuspendCatching { AppPrefs.prefs(context, STORE).edit().clear().apply() }
    }

    private fun decode(raw: String): LoudnessEntry? = runSuspendCatching {
        val json = JSONObject(raw)
        LoudnessEntry(
            lufs = json.optDouble("lufs", 0.0),
            truePeakDb = json.optDouble("tp", 0.0),
            partial = json.optBoolean("partial", false),
            measuredAt = json.optLong("at", 0L),
            version = json.optInt("v", -1),
        )
    }.getOrNull()?.takeIf { entry ->
        // The sentinel for a silent window must survive: it is what keeps
        // a silent track from being measured again on every play.
        entry.lufs.isFinite() && !entry.lufs.isNaN() &&
            (abs(entry.lufs) < 120.0 || entry.lufs == SILENT_LUFS) &&
            entry.truePeakDb.isFinite()
    }

    private fun encode(entry: LoudnessEntry): String = JSONObject()
        .put("v", entry.version)
        .put("lufs", entry.lufs)
        .put("tp", entry.truePeakDb)
        .put("partial", entry.partial)
        .put("at", entry.measuredAt)
        .toString()
}
