/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __| '_ \ / _ \| __|
 * | |\  \ | |  __/\__ \ |_) | (_) | |_ 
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

package com.quackify.backend.library

import android.content.Context
import android.os.SystemClock
import com.quackify.backend.core.auth.AccountEpoch
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.ClientToken
import com.quackify.backend.core.net.Net
import com.quackify.backend.model.LyricLine
import com.quackify.backend.model.TrackLyrics
import org.json.JSONObject

private val log = Logs.of(Logs.Module.LYRICS)

object LyricsSource {

    private const val SPCLIENT = "https://spclient.wg.spotify.com"

    private const val MISSING_TTL = 300_000L

    private const val MISSING_LIMIT = 256

    private data class MissingKey(val epoch: Long, val uri: String)

    /** The 404s the endpoint answered with, held short so a track the
     *  catalogue genuinely has no lyrics for stops being asked every play,
     *  while anything else — auth, transport, another code — keeps its
     *  right to a fresh answer. */
    private val missing = LinkedHashMap<MissingKey, Long>()

    suspend fun lyrics(context: Context, trackUri: String): TrackLyrics? {
        val id = trackUri.substringAfterLast(":", "")
        if (!trackUri.startsWith("spotify:track:") || id.isBlank()) return null
        val key = MissingKey(AccountEpoch.current(), trackUri)
        val now = SystemClock.elapsedRealtime()
        if (synchronized(missing) { (missing[key] ?: 0L) > now }) return null
        val token = EncoreAuth.token(context)
        if (token.isBlank()) {
            log.w("lyrics: no token")
            return null
        }
        val url = "$SPCLIENT/color-lyrics/v2/track/$id" +
            "?format=json&vocalRemoval=false&market=from_token"
        val response = Net.get(url, spHeaders(context), "lyrics") ?: return null
        if (key.epoch != AccountEpoch.current()) return null
        if (!response.ok) {
            if (response.code == 404) synchronized(missing) {
                missing.entries.removeAll { it.key.epoch != key.epoch || it.value <= now }
                missing[key] = SystemClock.elapsedRealtime() + MISSING_TTL
                while (missing.size > MISSING_LIMIT) missing.remove(missing.keys.first())
            }
            log.w("lyrics $id http ${response.code}")
            return null
        }
        val node = response.json()?.optJSONObject("lyrics") ?: run {
            log.i("lyrics $id none")
            return null
        }
        val lines = node.optJSONArray("lines") ?: return null
        val parsed = (0 until lines.length()).mapNotNull { i ->
            val line = lines.optJSONObject(i) ?: return@mapNotNull null
            val text = line.optString("words").trim()
            if (text.isBlank()) null
            else LyricLine(
                startTimeMs = line.optString("startTimeMs").toLongOrNull() ?: 0L,
                text = text,
            )
        }
        if (parsed.isEmpty()) return null
        val synced = node.optString("syncType") == "LINE_SYNCED"
        val provider = node.optString("provider")
        val colors = response.json()?.optJSONObject("colors")
        log.i("lyrics $id lines=${parsed.size} synced=$synced provider='$provider'")
        if (key.epoch != AccountEpoch.current()) return null
        return TrackLyrics(
            lines = parsed,
            provider = provider,
            synced = synced,
            backgroundColor = colors?.optLong("background")?.toInt(),
            textColor = colors?.optLong("text")?.toInt(),
            highlightTextColor = colors?.optLong("highlightText")?.toInt(),
        )
    }

    private suspend fun spHeaders(context: Context): Map<String, String> = buildMap {
        put("Authorization", "Bearer ${EncoreAuth.token(context)}")
        put("Accept", "application/json")
        put("app-platform", "WebPlayer")
        put("User-Agent", Net.DESKTOP_UA)
        ClientToken.get(context).takeIf { it.isNotBlank() }?.let { put("client-token", it) }
    }
}
