/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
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

package com.quackify.backend.api

import android.content.Context

/**
 * Public face of listen reporting: the playback bridge tells it when a
 * track started and when it was left behind, and it decides what deserves
 * to be filed upstream.
 *
 * The server counts a track into the account's recents once it was really
 * heard, so the only report that matters here is the finished one, and it
 * is filed when the listened share crosses the same kind of threshold the
 * official players apply: most of the track, or a long stretch of a very
 * long one.
 */
object ListenReporter {

    /** A listen shorter than this never counts, whatever the track's length. */
    private const val MIN_LISTEN_MS = 30_000L

    /** A listen of at least this share of the track counts as heard. */
    private const val HEARD_SHARE = 0.5

    private const val EVENT_FINISHED = "playback_finished"

    data class Started(
        val uri: String,
        val uid: String,
        val contextUri: String,
        val contextIndex: Int,
    )

    data class Left(
        val started: Started,
        val msPlayed: Long,
        val msDuration: Long,
        val reasonEnd: String,
    )

    /**
     * True when the listened time is enough for the server-side recents
     * feed to count the track. A short podcast episode or a half-heard
     * three-minute song both pass; a ten-second browse does not.
     */
    fun countsAsListened(msPlayed: Long, msDuration: Long): Boolean {
        if (msPlayed < MIN_LISTEN_MS) return false
        if (msDuration <= 0L) return true
        return msPlayed >= (msDuration * HEARD_SHARE).toLong()
    }

    /**
     * Files the record for a track that was just left behind. Returns
     * false when the listen was too short to matter (nothing was sent).
     */
    suspend fun reportLeft(context: Context, left: Left): Boolean {
        if (!countsAsListened(left.msPlayed, left.msDuration)) return false
        val s = left.started
        val fields = buildMap {
            put("uri", s.uri)
            if (s.uid.isNotBlank()) put("uid", s.uid)
            if (s.contextUri.isNotBlank()) put("context_uri", s.contextUri)
            if (s.contextIndex >= 0) put("track_index", s.contextIndex.toString())
            put("ms_played", left.msPlayed.toString())
            if (left.msDuration > 0L) put("ms_duration", left.msDuration.toString())
            put("reason_end", left.reasonEnd)
            put("platform", "WebPlayer")
        }
        return ListenReportTransport.deliver(
            context,
            PendingPlayReport(EVENT_FINISHED, fields),
        )
    }
}
