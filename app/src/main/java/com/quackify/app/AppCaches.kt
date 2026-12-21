package com.quackify.app

import android.content.Context
import com.quackify.backend.core.net.BundleHashes
import com.quackify.backend.core.net.Pathfinder
import com.quackify.backend.library.lyrics.LyricsTranslation
import com.quackify.backend.player.OfflineSongs
import com.quackify.backend.player.PlayerCaches
import com.quackify.backend.player.SongCache
import com.quackify.backend.player.YtMusicStreams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object AppCaches {

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        SongCache.warm(context)
        SongCache.clear(context)
        OfflineSongs.clear(context)
        PlayerCaches.clear(context)
        LyricsTranslation.clear(context)
        YtMusicStreams.clearCache(context)
        BundleHashes.clear(context)
        Pathfinder.clear(context)
        clearWebViewCaches(context)
        context.cacheDir.listFiles()?.forEach { entry ->
            when {
                entry.name == "song_cache" -> Unit
                entry.isDirectory -> entry.deleteRecursively()
                else -> entry.delete()
            }
        }
    }

    private fun clearWebViewCaches(context: Context) {
        val profile = File(context.dataDir, "app_webview")
        if (!profile.isDirectory) return
        val dirs = profile.walkTopDown()
            .filter { file -> file.isDirectory && file.name in WEBVIEW_CACHE_DIRS }
            .toList()
        dirs.forEach { dir -> dir.deleteRecursively() }
    }

    private val WEBVIEW_CACHE_DIRS = setOf(
        "Cache",
        "Cache_Data",
        "Code Cache",
        "GPUCache",
        "GrShaderCache",
        "DawnCache",
        "DawnGraphiteCache",
        "DawnWebGPUCache",
        "Shared Dictionary Cache",
        "CacheStorage",
        "ScriptCache",
        "blob_storage",
    )
}
