/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__/ _ \/ __/ '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |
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

package com.quackify.backend.core.time

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.quackify.backend.core.util.runSuspendCatching

/**
 * Parses the feed timestamps the API hands out — `2026-12-01T10:00:00Z`, with
 * an optional fractional part — into epoch milliseconds.
 *
 * `java.time` only exists from API 26 and this app runs from API 24: on
 * Android 7 every `Instant.parse` call dies with a `NoClassDefFoundError`
 * that any `runCatching` around it silently swallows into a null — and that
 * null is how a whole feed of "untimed" items stopped being announced after
 * the first run. This parser is built on `SimpleDateFormat`, which has been
 * on every Android there is.
 */
object IsoTime {

    private val seconds: SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)

    init {
        seconds.timeZone = TimeZone.getTimeZone("UTC")
        seconds.isLenient = false
    }

    /** Epoch milliseconds, or null when the stamp is not an ISO-8601 UTC instant. */
    fun toEpochMillis(iso: String): Long? {
        val trimmed = iso.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.endsWith("Z") && !trimmed.endsWith("z")) return null
        val body = trimmed.dropLast(1)
        if (body.isEmpty()) return null
        val secondPart = body.substringBefore('.')
        val fractionPart = body.substringAfter('.', "")
        val base = runSuspendCatching { seconds.parse(secondPart)?.time }.getOrNull() ?: return null
        if (fractionPart.isEmpty()) return base
        // Fractional seconds: 1-3 digits carry the millis directly, more are
        // truncated (the feeds never send them, Instant.parse did the same).
        val millis = fractionPart.take(3).padEnd(3, '0').toIntOrNull() ?: return null
        return base + millis.coerceIn(0, 999)
    }
}
