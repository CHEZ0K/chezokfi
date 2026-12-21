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
 * You may view and audit this source code for personal and educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.player

import android.content.Context
import com.quackify.backend.core.store.AppPrefs

/**
 * The runtime switches of the native analysis engine. Every switch defaults
 * to the native path; the persisted fallback keeps the old Kotlin analyzer
 * reachable for comparison and for devices the library refuses to load on.
 */
internal object AutomixToggles {

    private const val STORE = "quackify.automix"

    private const val KEY_ENABLE_BEAT = "automix.enableBeat"

    private const val KEY_ENABLE_KEY = "automix.enableKey"

    private const val KEY_ENABLE_SECTIONS = "automix.enableSections"

    private const val KEY_ENABLE_VOCAL = "automix.enableVocal"

    private const val KEY_ENABLE_LOUDNESS = "automix.enableLoudness"

    private const val KEY_KOTLIN_FALLBACK = "automix.kotlinFallback"

    private const val KEY_RUN_BENCHMARK = "automix.benchmark"

    fun enableBeat(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_ENABLE_BEAT, true)

    fun enableKey(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_ENABLE_KEY, true)

    fun enableSections(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_ENABLE_SECTIONS, true)

    fun enableVocal(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_ENABLE_VOCAL, true)

    fun enableLoudness(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_ENABLE_LOUDNESS, true)

    fun kotlinFallback(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_KOTLIN_FALLBACK, false)

    fun benchmarkArmed(context: Context): Boolean =
        AppPrefs.getBoolean(context, STORE, KEY_RUN_BENCHMARK, false)

    fun consumeBenchmark(context: Context): Boolean {
        val armed = benchmarkArmed(context)
        if (armed) {
            AppPrefs.prefs(context, STORE).edit().putBoolean(KEY_RUN_BENCHMARK, false).apply()
        }
        return armed
    }

    fun nativePreferred(context: Context): Boolean =
        enableBeat(context) && !kotlinFallback(context)

    fun analysisFlags(context: Context): Int {
        var flags = 0
        if (enableBeat(context)) flags = flags or AutomixNative.FLAG_BEAT
        if (enableKey(context)) flags = flags or AutomixNative.FLAG_KEY
        if (enableSections(context)) flags = flags or AutomixNative.FLAG_SECTIONS
        if (enableVocal(context)) flags = flags or AutomixNative.FLAG_VOCAL
        if (enableLoudness(context)) flags = flags or AutomixNative.FLAG_LOUDNESS
        return flags
    }
}
