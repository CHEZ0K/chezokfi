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
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.app

import android.content.Context
import com.quackify.backend.core.store.AppPrefs
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

/**
 * Where each half-watched episode stands, so the home page can draw the
 * same heard-share line the official client draws under an episode card.
 *
 * Two writers feed it: the playback service, which stamps the live
 * position of the episode on deck every few seconds while it plays, and
 * the show reader, which folds in the server's own remembered position
 * whenever a show page is opened. Reads ask for a fraction by uri; an
 * episode nobody started, or one the server already calls finished,
 * has nothing to draw.
 *
 * The rows are kept in an ordered list, newest last, and trimmed from
 * the front: a map iterates in no order anyone can rely on, and a trim
 * that walks it could take the episode that is playing this minute.
 * Stamping moves the row to the end, so the episode on deck is never
 * the row the limit throws out.
 */
object EpisodeProgressStore {

    private const val PREFS = "quackify.client"
    private const val KEY = "episodeProgress"

    /** How many rows of the diary are kept; episodes are few. */
    private const val LIMIT = 60

    /** The heard share below which nothing is worth drawing. */
    private const val DRAWABLE_SHARE = 0.01f

    private class Row(val uri: String, val at: Long, val dur: Long)

    /** Stamps the live position of the episode on deck. */
    fun stamp(context: Context, episodeUri: String, positionMs: Long, durationMs: Long) {
        if (!episodeUri.startsWith("spotify:episode:")) return
        if (durationMs <= 0L) return
        write(context) { rows ->
            rows.removeAll { it.uri == episodeUri }
            rows.add(Row(episodeUri, positionMs.coerceIn(0L, durationMs), durationMs))
        }
    }

    /** Folds the server's remembered position for a show's episodes in. */
    fun absorb(context: Context, rows: List<Pair<String, Pair<Long, Long>>>) {
        if (rows.isEmpty()) return
        write(context) { current ->
            rows.forEach { (uri, pos) ->
                val (at, dur) = pos
                if (!uri.startsWith("spotify:episode:") || dur <= 0L) return@forEach
                val known = current.firstOrNull { it.uri == uri }
                // The server's number wins ties: it is the one every other
                // client also shows.
                if (known == null) {
                    current.add(Row(uri, at.coerceIn(0L, dur), dur))
                } else if (known.at <= at) {
                    val index = current.indexOf(known)
                    current[index] = Row(uri, at.coerceIn(0L, dur), dur)
                }
            }
        }
    }

    /** The heard share of an episode, or null when there is nothing to draw. */
    fun fractionOf(context: Context, episodeUri: String): Float? {
        if (!episodeUri.startsWith("spotify:episode:")) return null
        val row = read(context).firstOrNull { it.uri == episodeUri } ?: return null
        if (row.dur <= 0L) return null
        val fraction = (row.at.toFloat() / row.dur).coerceIn(0f, 1f)
        return if (fraction >= DRAWABLE_SHARE && fraction < 1f) fraction else null
    }

    private fun read(context: Context, key: String = keyFor(context)): MutableList<Row> {
        val raw = AppPrefs.prefs(context, PREFS).getString(key, null)
            ?: return mutableListOf()
        return runSuspendCatching { parse(raw) }.getOrDefault(mutableListOf())
    }

    /**
     * The first store was a map of uri to its position, an order no trim
     * could rely on; its rows are read in whatever order the map hands
     * them over, and from then on the list keeps them newest last.
     */
    private fun parse(raw: String): MutableList<Row> {
        val rows = mutableListOf<Row>()
        runSuspendCatching { JSONObject(raw) }.getOrNull()?.let { old ->
            old.keys().forEach { uri ->
                val node = old.optJSONObject(uri) ?: return@forEach
                val dur = node.optLong("dur", 0L)
                if (uri.startsWith("spotify:episode:") && dur > 0L) {
                    rows.add(Row(uri, node.optLong("at", 0L), dur))
                }
            }
            return rows
        }
        val array = runSuspendCatching { JSONArray(raw) }.getOrNull() ?: return rows
        for (index in 0 until array.length()) {
            val node = array.optJSONObject(index) ?: continue
            val uri = node.optString("u")
            val dur = node.optLong("dur", 0L)
            if (uri.startsWith("spotify:episode:") && dur > 0L) {
                rows.add(Row(uri, node.optLong("at", 0L), dur))
            }
        }
        return rows
    }

    @Synchronized
    private fun write(context: Context, mutate: (MutableList<Row>) -> Unit) {
        val key = keyFor(context)
        val rows = read(context, key)
        mutate(rows)
        // Trim to the newest rows so the store cannot grow without end:
        // the front is the longest-untouched row, never the episode whose
        // stamp just moved it to the back.
        while (rows.size > LIMIT) rows.removeAt(0)
        val array = JSONArray()
        rows.forEach { row ->
            array.put(JSONObject().put("u", row.uri).put("at", row.at).put("dur", row.dur))
        }
        AppPrefs.prefs(context, PREFS).edit()
            .putString(key, array.toString())
            .apply()
    }

    /** Progress belongs to the account that heard it. */
    private fun keyFor(context: Context): String {
        val account = com.quackify.backend.core.auth.EncoreAuth.activeAccountId(context)
        return if (account.isBlank()) KEY else "$KEY.$account"
    }
}
