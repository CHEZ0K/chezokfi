/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 *    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \/_|  \___||___/ .__/ \___/ \__|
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

package com.quackify.backend.player

import android.content.Context
import android.media.MediaDataSource
import com.quackify.backend.core.log.Logs
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.MP3)

/**
 * The offline song store: a fully landed alternate stream, promoted from the
 * scratch it streamed into and kept whole under the track it plays for. Only
 * unencrypted bodies belong here — the alternate stream is plain bytes, so a
 * copy on disk plays with no licence round trip and no wire; the catalogue's
 * own files stay out, because their bytes are ciphertext the licence endpoint
 * alone can turn back into sound.
 *
 * The store rides the song cache's own size limit, so "cached songs" stays
 * one budget: the oldest copies fall away when the limit is crossed, and a
 * limit of zero promotes nothing at all.
 */
object OfflineSongs {

    private const val DIR = "offline_songs"

    /** How many copies the store keeps when no byte limit says otherwise. */
    private const val MAX_COPIES = 300

    /** Hands out the completed copy a track uri has on disk, if it has one. */
    fun open(context: Context, trackUri: String): MediaDataSource? {
        val file = bodyFile(context, trackUri).takeIf { it.exists() } ?: return null
        val handle = runSuspendCatching { RandomAccessFile(file, "r") }.getOrNull() ?: return null
        val size = runSuspendCatching { handle.length() }.getOrDefault(0L)
        if (size <= 0L) {
            runSuspendCatching { handle.close() }
            return null
        }
        return FileSource(handle, size)
    }

    /** The stream a track would play through here, meta and all, if any. */
    fun stream(context: Context, trackUri: String): YtStream? {
        val meta = meta(context, trackUri) ?: return null
        return YtStream(
            videoId = meta.optString("videoId"),
            url = meta.optString("url"),
            bitrate = meta.optInt("bitrate", 128_000),
            mime = meta.optString("mime", "audio/mp4"),
            headers = emptyMap(),
            head = ByteArray(0),
            total = meta.optLong("total"),
            lengthMs = meta.optLong("lengthMs"),
        )
    }

    /** Whether the track has a whole, playable copy on disk. */
    fun has(context: Context, trackUri: String): Boolean =
        bodyFile(context, trackUri).exists() && meta(context, trackUri) != null

    /**
     * Promotes a fully landed body into the store. The scratch's readers
     * keep reading through their open handle — the promoted file is its
     * own from here, and the scratch's later teardown deletes nothing of
     * it.
     */
    fun promote(context: Context, trackUri: String, stream: YtStream?, scratch: File, total: Long) {
        if (stream == null) return
        if (total <= 0L) return
        if (SongCache.limitMb(context) == 0) return
        val body = bodyFile(context, trackUri)
        val meta = metaFile(context, trackUri)
        runSuspendCatching {
            body.parentFile?.mkdirs()
            if (body.exists()) {
                // A second landing of the same track only refreshes it.
                body.setLastModified(System.currentTimeMillis())
                return
            }
            if (!scratch.renameTo(body)) scratch.copyTo(body, overwrite = true)
            meta.writeText(
                JSONObject()
                    .put("url", stream.url)
                    .put("bitrate", stream.bitrate)
                    .put("mime", stream.mime)
                    .put("total", stream.total)
                    .put("lengthMs", stream.lengthMs)
                    .put("videoId", stream.videoId)
                    .toString()
            )
            log.i("offline song stored '${trackUri.takeLast(24)}' ${stream.total}B")
            trim(context)
        }.onFailure {
            log.w("offline song could not be stored: ${it.message}")
        }
    }

    /** Drops every stored copy — the bodies and their meta side by side. */
    fun clear(context: Context) {
        runSuspendCatching {
            dir(context).listFiles()?.forEach { file ->
                runSuspendCatching { file.delete() }
            }
            log.i("offline songs cleared")
        }
    }

    private fun trim(context: Context) {
        val dir = dir(context)
        val bodies = dir.listFiles { file -> file.extension == "bin" } ?: return
        val limitBytes = SongCache.limitMb(context) * 1024L * 1024L
        var held = bodies.sumOf { it.length() }
        var copies = bodies.size
        if (held <= limitBytes && copies <= MAX_COPIES) return
        val oldest = bodies.sortedBy { it.lastModified() }
        for (file in oldest) {
            if (held <= limitBytes && copies <= MAX_COPIES) break
            held -= file.length()
            copies--
            runSuspendCatching { file.delete() }
            runSuspendCatching { metaFile(context, file).delete() }
        }
    }

    /** The meta that rode in with [bodyFileFor], whatever uri named it. */
    private fun metaFile(context: Context, bodyFile: File): File =
        File(bodyFile.parentFile, bodyFile.nameWithoutExtension + ".json")

    private fun dir(context: Context): File = File(context.cacheDir, DIR)

    private fun bodyFile(context: Context, trackUri: String): File =
        File(dir(context), sha256(trackUri) + ".bin")

    private fun metaFile(context: Context, trackUri: String): File =
        File(dir(context), sha256(trackUri) + ".json")

    private fun meta(context: Context, trackUri: String): JSONObject? {
        val file = metaFile(context, trackUri)
        if (!file.exists()) return null
        return runSuspendCatching { JSONObject(file.readText()) }.getOrNull()
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** A read-only file body: every read serves off the disk copy alone. */
    private class FileSource(
        private val handle: RandomAccessFile,
        private val size: Long,
    ) : MediaDataSource() {

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size <= 0) return 0
            if (position >= this.size) return -1
            val count = minOf(size.toLong(), this.size - position).toInt()
            synchronized(handle) {
                handle.seek(position)
                var read = 0
                while (read < count) {
                    val got = handle.read(buffer, offset + read, count - read)
                    if (got < 0) return -1
                    read += got
                }
            }
            return count
        }

        override fun getSize(): Long = size

        override fun close() {
            runSuspendCatching { handle.close() }
        }
    }
}
