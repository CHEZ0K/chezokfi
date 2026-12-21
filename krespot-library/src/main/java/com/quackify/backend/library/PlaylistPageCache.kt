/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 *    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \/_|  \___||___/ .__/ \___/ \__/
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
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.COLLECTION)

/**
 * The playlist page's own shelf copy: every successful fetch's raw page,
 * filed under the playlist's uri, so a playlist that will not load — no
 * network, a refusing endpoint — still opens on the page it last wore.
 * The stored page is the endpoint's own answer, not a digest of it, so
 * the caller parses it exactly as it parses a fresh one and nothing about
 * the model above has to learn to serialize itself. Only the first page
 * is kept; pagination always asks the wire.
 */
internal object PlaylistPageCache {

    private const val DIR = "playlist_cache"

    /** How many pages stay on the shelf before the oldest falls off. */
    private const val LIMIT = 24

    /** A page older than this no longer answers for the playlist: it is a
     * stale copy, not the wire's last word, and serving it any longer would
     * hide every change made elsewhere since. */
    private const val MAX_AGE_MS = 60 * 60_000L

    fun store(context: Context, uri: String, page: JSONObject) {
        runSuspendCatching {
            val file = fileFor(context, uri)
            file.parentFile?.mkdirs()
            file.writeText(page.toString())
            trim(context)
        }.onFailure {
            log.w("page cache could not store '${uri.takeLast(16)}': ${it.message}")
        }
    }

    fun load(context: Context, uri: String): JSONObject? {
        val file = fileFor(context, uri)
        if (!file.exists()) return null
        if (System.currentTimeMillis() - file.lastModified() > MAX_AGE_MS) return null
        return runSuspendCatching { JSONObject(file.readText()) }
            .onFailure {
                log.w("page cache could not read '${uri.takeLast(16)}': ${it.message}")
            }
            .getOrNull()
    }

    private fun trim(context: Context) {
        val dir = dir(context)
        val files = dir.listFiles() ?: return
        if (files.size <= LIMIT) return
        files.sortedBy { it.lastModified() }
            .take(files.size - LIMIT)
            .forEach { file -> runSuspendCatching { file.delete() } }
    }

    private fun dir(context: Context): File = File(context.filesDir, DIR)

    private fun fileFor(context: Context, uri: String): File =
        File(dir(context), sha256(EncoreAuth.activeAccountId(context) + "|" + uri) + ".json")

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
