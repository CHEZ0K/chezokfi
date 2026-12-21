package com.quackify.app

import android.content.Context
import com.quackify.backend.core.store.AppPrefs
import org.json.JSONObject
import java.util.Calendar
import com.quackify.backend.core.util.runSuspendCatching

data class PlayStatsSnapshot(
    val totalMs: Long = 0L,
    val loginStreak: Int = 0,
    val listenStreak: Int = 0,
    val topArtistName: String = "",
    val topArtistUri: String = "",
    val topArtistPlays: Int = 0,
    val topPlaylistName: String = "",
    val topPlaylistUri: String = "",
    val topPlaylistPlays: Int = 0,
    val daysMs: Map<String, Long> = emptyMap(),
    val loginDays: Set<String> = emptySet(),
    val topArtists: List<PlayTally> = emptyList(),
    val topPlaylists: List<PlayTally> = emptyList(),
)

data class PlayTally(
    val uri: String = "",
    val name: String = "",
    val plays: Int = 0,
)

object PlayStats {

    private const val PREFS = "quackify.client"
    private const val KEY = "playStats"
    private const val TOP_LIST_LIMIT = 5
    private const val DAY_KEEP = 35

    fun snapshot(context: Context): PlayStatsSnapshot {
        return snapshotOf(read(context))
    }

    /** Clears the active account's stats; paired with the diary wipe. */
    fun clear(context: Context) {
        prefs(context).edit().remove(keyFor(context)).apply()
    }

    fun recordLogin(context: Context): PlayStatsSnapshot {
        val root = read(context)
        val today = dayKey()
        if (root.optString("lastLoginDay") != today) {
            root.put("loginStreak", nextStreak(root.optInt("loginStreak"), root.optString("lastLoginDay")))
            root.put("lastLoginDay", today)
            markDay(root, "loginDays", today)
            write(context, root)
        }
        return snapshotOf(root)
    }

    fun recordListen(context: Context) {
        val root = read(context)
        val today = dayKey()
        if (root.optString("lastListenDay") != today) {
            root.put("listenStreak", nextStreak(root.optInt("listenStreak"), root.optString("lastListenDay")))
            root.put("lastListenDay", today)
            write(context, root)
        }
    }

    fun addPlayedMs(context: Context, ms: Long) {
        if (ms <= 0L) return
        val root = read(context)
        root.put("totalMs", root.optLong("totalMs") + ms)
        val days = root.optJSONObject("days") ?: JSONObject().also { root.put("days", it) }
        val today = dayKey()
        days.put(today, days.optLong(today) + ms)
        pruneDays(days)
        write(context, root)
    }

    fun tallyArtist(context: Context, uri: String, name: String) {
        if (!uri.startsWith("spotify:artist:") || name.isBlank()) return
        val root = read(context)
        bump(root, "artists", uri, name)
        write(context, root)
    }

    fun tallyPlaylist(context: Context, uri: String, name: String) {
        if (!uri.startsWith("spotify:playlist:") || name.isBlank()) return
        val root = read(context)
        bump(root, "playlists", uri, name)
        write(context, root)
    }

    private fun bump(root: JSONObject, section: String, uri: String, name: String) {
        val nodes = root.optJSONObject(section) ?: JSONObject().also { root.put(section, it) }
        val node = nodes.optJSONObject(uri) ?: JSONObject().also { nodes.put(uri, it) }
        node.put("name", name)
        node.put("plays", node.optInt("plays") + 1)
    }

    private fun snapshotOf(root: JSONObject): PlayStatsSnapshot {
        fun topList(section: String): List<PlayTally> {
            val nodes = root.optJSONObject(section) ?: return emptyList()
            val out = mutableListOf<PlayTally>()
            val keys = nodes.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val node = nodes.optJSONObject(key) ?: continue
                val plays = node.optInt("plays")
                if (plays <= 0) continue
                out += PlayTally(if (key.startsWith("spotify:")) key else "", node.optString("name"), plays)
            }
            return out.sortedByDescending { it.plays }.take(TOP_LIST_LIMIT)
        }
        val topArtists = topList("artists")
        val topPlaylists = topList("playlists")
        val daysMs = mutableMapOf<String, Long>()
        root.optJSONObject("days")?.let { days ->
            val keys = days.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                daysMs[key] = days.optLong(key)
            }
        }
        val loginDays = mutableSetOf<String>()
        root.optJSONObject("loginDays")?.let { marks ->
            val keys = marks.keys()
            while (keys.hasNext()) loginDays += keys.next()
        }
        val topArtist = topArtists.firstOrNull()
        val topPlaylist = topPlaylists.firstOrNull()
        return PlayStatsSnapshot(
            totalMs = root.optLong("totalMs"),
            loginStreak = root.optInt("loginStreak"),
            listenStreak = root.optInt("listenStreak"),
            topArtistName = topArtist?.name.orEmpty(),
            topArtistUri = topArtist?.uri.orEmpty(),
            topArtistPlays = topArtist?.plays ?: 0,
            topPlaylistName = topPlaylist?.name.orEmpty(),
            topPlaylistUri = topPlaylist?.uri.orEmpty(),
            topPlaylistPlays = topPlaylist?.plays ?: 0,
            daysMs = daysMs,
            loginDays = loginDays,
            topArtists = topArtists,
            topPlaylists = topPlaylists,
        )
    }

    private fun markDay(root: JSONObject, section: String, day: String) {
        val marks = root.optJSONObject(section) ?: JSONObject().also { root.put(section, it) }
        marks.put(day, 1)
        pruneDays(marks)
    }

    private fun pruneDays(section: JSONObject) {
        val keys = mutableListOf<String>()
        val iterator = section.keys()
        while (iterator.hasNext()) keys += iterator.next()
        if (keys.size <= DAY_KEEP) return
        val ordered = keys.sortedBy(::dayOrdinal)
        for (key in ordered.subList(0, ordered.size - DAY_KEEP)) section.remove(key)
    }

    private fun dayOrdinal(key: String): Long {
        val parts = key.split("-")
        val year = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val day = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        return year * 1000L + day
    }

    private fun nextStreak(current: Int, lastDay: String): Int =
        if (lastDay == dayKey(1)) current + 1 else 1

    private fun dayKey(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -offsetDays)
        return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    }

    private fun read(context: Context): JSONObject {
        val raw = prefs(context).getString(keyFor(context), null) ?: return JSONObject()
        return runSuspendCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
    }

    private fun write(context: Context, root: JSONObject) {
        prefs(context).edit().putString(keyFor(context), root.toString()).apply()
    }

    /** Stats belong to the account that earned them, like the diary itself. */
    private fun keyFor(context: Context): String {
        val account = com.quackify.backend.core.auth.EncoreAuth.activeAccountId(context)
        return if (account.isBlank()) KEY else "$KEY.$account"
    }

    private fun prefs(context: Context) = AppPrefs.prefs(context, PREFS)
}
