package com.quackify.compose.downloads

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

object LocalPlaylists {

    data class Playlist(
        val id: String,
        val name: String,
        val createdAt: Long,
        val trackUris: List<String>,
    )

    private const val STORE = "local_playlists.json"
    private const val ID_PREFIX = "quackify:local:playlist:"

    private val store = MutableStateFlow<List<Playlist>>(emptyList())

    @Volatile
    private var loaded = false
    private val loadLock = Any()

    val playlists: StateFlow<List<Playlist>> = store.asStateFlow()

    fun load(context: Context) {
        synchronized(loadLock) {
            if (loaded) return
            loaded = true
            val file = File(context.filesDir, STORE)
            if (!file.exists()) return
            val entries = runSuspendCatching {
                val array = JSONArray(file.readText())
                buildList {
                    for (index in 0 until array.length()) {
                        val json = array.optJSONObject(index) ?: continue
                        val trackArray = json.optJSONArray("tracks") ?: continue
                        add(
                            Playlist(
                                id = json.optString("id"),
                                name = json.optString("name"),
                                createdAt = json.optLong("createdAt"),
                                trackUris = buildList {
                                    for (trackIndex in 0 until trackArray.length()) {
                                        trackArray.optString(trackIndex).takeIf { it.isNotBlank() }
                                            ?.let { add(it) }
                                    }
                                },
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
            store.value = entries.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        }
    }

    private fun persist(context: Context) {
        val array = JSONArray()
        store.value.forEach { playlist ->
            array.put(
                JSONObject()
                    .put("id", playlist.id)
                    .put("name", playlist.name)
                    .put("createdAt", playlist.createdAt)
                    .put("tracks", JSONArray(playlist.trackUris))
            )
        }
        runSuspendCatching {
            File(context.filesDir, STORE).writeText(array.toString())
        }
    }

    fun byId(id: String): Playlist? = store.value.firstOrNull { it.id == id }

    fun create(context: Context, name: String): Playlist? {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return null
        load(context)
        val playlist = Playlist(
            id = ID_PREFIX + System.currentTimeMillis().toString(36),
            name = trimmed,
            createdAt = System.currentTimeMillis(),
            trackUris = emptyList(),
        )
        store.value = store.value + playlist
        persist(context)
        return playlist
    }

    fun rename(context: Context, id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        load(context)
        store.value = store.value.map {
            if (it.id == id) it.copy(name = trimmed) else it
        }
        persist(context)
    }

    fun delete(context: Context, id: String) {
        load(context)
        store.value = store.value.filterNot { it.id == id }
        persist(context)
    }

    /** Wipes every local playlist — the reset of Local Files takes the
     *  playlists built out of the files with them. */
    fun clear(context: Context) {
        load(context)
        store.value = emptyList()
        persist(context)
    }

    fun contains(id: String, trackUri: String): Boolean =
        byId(id)?.trackUris?.contains(trackUri) == true

    fun toggleTrack(context: Context, id: String, trackUri: String): Boolean {
        if (trackUri.isBlank()) return false
        load(context)
        val target = byId(id) ?: return false
        val next = if (target.trackUris.contains(trackUri)) {
            target.trackUris - trackUri
        } else {
            target.trackUris + trackUri
        }
        store.value = store.value.map {
            if (it.id == id) it.copy(trackUris = next) else it
        }
        persist(context)
        return next.contains(trackUri)
    }
}
