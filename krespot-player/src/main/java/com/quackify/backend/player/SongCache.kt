/*
 *  _   __                          _   
 * | | / /                         | |  
 * |/ / _ __ ___  ___ _ __   ___ | |_ 
 *    \| '__/ _ \/ __| '_ \ / _ \| __|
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

package com.quackify.backend.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.store.AppPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.PLAYER)

object SongCache {

    const val STORE = "quackify.client"
    const val LIMIT_MB_PREF = "songCacheLimitMb"
    const val DEFAULT_LIMIT_MB = 512
    const val MAX_LIMIT_MB = 4096

    private const val DIR = "song_cache"
    private const val META_PREFS = "quackify.songcache"

    data class Entry(
        val trackUri: String,
        val title: String,
        val artist: String,
        val sizeBytes: Long,
    )

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var limitBytes: Long = 0L

    /** Set once the foreign-key sweep has run this process, so the sheet and
     *  the warm never walk the cache twice for the same dirt. */
    @Volatile
    private var swept = false

    /** Cache instances currently serving an open read, and how many hold
     *  them: a swapped-out cache must never be released under a live
     *  CacheDataSource, because media3's checkState(!released) turns the
     *  next read into a fatal source error. */
    private val readers = HashMap<SimpleCache, Int>()

    fun limitMb(context: Context): Int =
        AppPrefs.getInt(context, STORE, LIMIT_MB_PREF, DEFAULT_LIMIT_MB)
            .coerceIn(0, MAX_LIMIT_MB)

    fun setLimitMb(context: Context, mb: Int) {
        val clamped = mb.coerceIn(0, MAX_LIMIT_MB)
        AppPrefs.prefs(context, STORE).edit().putInt(LIMIT_MB_PREF, clamped).apply()
        if (clamped == 0) clear(context)
        log.i("song cache limit set to ${clamped}MB")
    }

    @Synchronized
    fun get(context: Context): SimpleCache {
        val bytes = limitMb(context) * 1024L * 1024L
        val existing = cache
        if (existing != null && limitBytes == bytes) return existing
        // A limit change lands only once no reader holds the old cache: the
        // swap is deferred (the next readerless get() takes it) instead of
        // releasing an instance an in-flight load still points at.
        if (existing != null && (readers[existing] ?: 0) > 0) return existing
        if (existing != null) {
            runSuspendCatching { existing.release() }
            cache = null
        }
        limitBytes = bytes
        return SimpleCache(
            File(context.cacheDir, DIR),
            LeastRecentlyUsedCacheEvictor(bytes),
            StandaloneDatabaseProvider(context),
        ).also { cache = it }
    }

    @Synchronized
    internal fun acquire(context: Context): SimpleCache {
        val instance = get(context)
        readers[instance] = (readers[instance] ?: 0) + 1
        return instance
    }

    @Synchronized
    internal fun handBack(instance: SimpleCache) {
        val held = readers[instance] ?: return
        if (held <= 1) readers.remove(instance) else readers[instance] = held - 1
    }

    fun factory(context: Context): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(get(context))
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    @Synchronized
    fun touch(trackUri: String, context: Context, title: String = "", artist: String = "") {
        if (!trackUri.startsWith("spotify:track:")) return
        val instance = get(context)
        if (title.isNotBlank()) {
            val meta = metaOf(context)
            meta.put(trackUri, JSONObject()
                .put("title", title)
                .put("artist", artist))
            writeMeta(context, meta)
        }
        log.i("song cache touched '$trackUri'")
    }

    @Synchronized
    fun entries(context: Context): List<Entry> {
        val instance = get(context)
        sweepForeign(instance)
        val meta = metaOf(context)
        return instance.keys.mapNotNull { key ->
            val node = meta.optJSONObject(key)
            Entry(
                trackUri = key,
                title = node?.optString("title").orEmpty(),
                artist = node?.optString("artist").orEmpty(),
                sizeBytes = runSuspendCatching { instance.getCachedSpans(key).sumOf { it.length } }
                    .getOrDefault(0L),
            )
        }
    }

    @Synchronized
    fun remove(context: Context, trackUri: String) {
        val instance = cache ?: return
        runSuspendCatching { instance.removeResource(trackUri) }
            .onFailure { log.w("song cache could not drop '$trackUri': ${it.message}") }
        val meta = metaOf(context)
        meta.remove(trackUri)
        writeMeta(context, meta)
    }

    @Synchronized
    fun clear(context: Context): Boolean {
        var allRemoved = true
        cache?.let { instance ->
            instance.keys.toList().forEach { key ->
                if (!removeResource(instance, key)) allRemoved = false
            }
        }
        writeMeta(context, JSONObject())
        log.i("song cache cleared")
        return allRemoved
    }

    /** Builds the cache and its index ahead of the first ask, so entries
     *  answer with their keys as soon as a sheet wants them. Heavy I/O —
     *  call it off the main thread. */
    @Synchronized
    fun warm(context: Context) {
        sweepForeign(get(context))
    }

    /**
     * The song cache is for catalogued songs under their track uri. Keys
     * that are not a spotify row — a local file path the analysis window
     * once leaked in before its items carried the local rendition key —
     * answer to no sheet row the user can name, so they leave once per
     * process, from the same calls the sheet and the warm already make.
     */
    private fun sweepForeign(instance: SimpleCache) {
        if (swept) return
        swept = true
        var dropped = 0
        instance.keys.toList().forEach { key ->
            if (!key.startsWith("spotify:")) {
                if (removeResource(instance, key)) dropped++
            }
        }
        if (dropped > 0) log.i("song cache swept $dropped foreign row(s) the old analysis window leaked")
    }

    /** The cache's disk footprint, read straight from the directory. The
     *  index's own cacheSpace answers zero until its background load has
     *  landed, so a fresh process that asked before the load read an empty
     *  label over a directory full of spans — while the sheet a tap later
     *  listed them all. The directory has no such settling to wait for.
     *  The walk goes all the way down because media3 files every resource
     *  under its own subdirectory — a flat pass over the root only ever
     *  met the index files and read a stubborn "0 B" over a full cache. */
    fun sizeBytes(context: Context): Long =
        File(context.cacheDir, DIR)
            .walkTopDown()
            .filter { it.isFile && !it.name.startsWith(".") }
            .sumOf { it.length() }

    private fun metaOf(context: Context): JSONObject {
        val raw = AppPrefs.prefs(context, META_PREFS).getString("meta", null) ?: return JSONObject()
        return runSuspendCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    private fun writeMeta(context: Context, meta: JSONObject) {
        AppPrefs.prefs(context, META_PREFS).edit().putString("meta", meta.toString()).apply()
    }

    private fun removeResource(instance: SimpleCache, key: String): Boolean =
        runSuspendCatching { instance.removeResource(key) }
            .onFailure { log.w("song cache could not drop '$key': ${it.message}") }
            .isSuccess
}
