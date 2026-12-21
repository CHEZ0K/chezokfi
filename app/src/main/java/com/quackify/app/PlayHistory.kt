package com.quackify.app

import android.content.Context
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.store.AppPrefs
import com.quackify.backend.model.TrackRow
import com.quackify.compose.playlist.TrackItem
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

data class PlayedTrack(
    val item: TrackItem,
    val playedAtMs: Long,
    val plays: Int = 1,
)

object PlayHistory {

    private const val PREFS = "quackify.client"
    private const val KEY = "playHistory"
    private const val LEGACY_KEY = "playHistory"
    private const val LIMIT = 200

    /**
     * Sessions installed through the Debug sp_dc door are experiments on an
     * account that is not really ours: nothing it plays may land in a
     * listening diary that outlives the session, so recording is a no-op
     * and the whole feature is hidden from the drawer while one is active.
     */
    fun enabled(context: Context): Boolean = !EncoreAuth.customSpDc(context)

    /** The diary is per account: each signed-in user keeps their own rows. */
    private fun keyFor(context: Context): String {
        val account = EncoreAuth.activeAccountId(context)
        return if (account.isBlank()) KEY else "$KEY.$account"
    }

    fun all(context: Context): List<PlayedTrack> {
        if (!enabled(context)) return emptyList()
        val raw = prefs(context).getString(keyFor(context), null)
            // Rows written before the diary learned about accounts belong to
            // whoever was the only account back then; the first per-account
            // read adopts them so nothing is lost on the upgrade.
            ?: prefs(context).getString(LEGACY_KEY, null)?.also { legacy ->
                if (legacy.isNotBlank()) {
                    prefs(context).edit()
                        .putString(keyFor(context), legacy)
                        .remove(LEGACY_KEY)
                        .apply()
                }
            }
            ?: return emptyList()

        val array = runSuspendCatching {
            JSONArray(raw)
        }.getOrNull() ?: return emptyList()

        val out = ArrayList<PlayedTrack>(array.length())

        for (i in 0 until array.length()) {
            val node = array.optJSONObject(i) ?: continue

            val uri = node.optString("uri")
            if (!uri.startsWith("spotify:track:") && !uri.startsWith("spotify:episode:")) continue

            val candidate = PlayedTrack(
                item = TrackItem(
                    title = node.optString("title"),
                    artist = node.optString("artist"),
                    uri = uri,
                    imageUrl = node.optString("image")
                        .takeIf { it.isNotBlank() },
                    albumUri = node.optString("albumUri"),
                    albumName = node.optString("albumName"),
                    artistUri = node.optString("artistUri"),
                    artistUris = node.optJSONArray("artistUris")
                        ?.let { uris -> (0 until uris.length()).map { uris.optString(it) } }
                        .orEmpty(),
                    isExplicit = node.optBoolean("explicit", false),
                    durationMs = node.optLong("durationMs", 0L),
                ),
                playedAtMs = node.optLong("at", 0L),
                plays = node.optInt("plays", 1).coerceAtLeast(1),
            )

            if (out.none { sameSong(it.item, candidate.item) && sameDay(it.playedAtMs, candidate.playedAtMs) }) {
                out += candidate
            }
        }

        return out
    }

    fun record(
        context: Context,
        track: TrackItem,
        playedAtMs: Long,
    ): List<PlayedTrack> {
        if (!enabled(context)) return emptyList()
        if (!track.uri.startsWith("spotify:track:") &&
            !track.uri.startsWith("spotify:episode:")
        ) {
            return all(context)
        }

        val previous = all(context)

        val enriched = if (track.imageUrl.isNullOrBlank() || track.artistUris.isEmpty()) {
            track.copy(
                imageUrl = track.imageUrl
                    ?: previous.firstOrNull { it.item.uri == track.uri }?.item?.imageUrl,
                artistUris = track.artistUris.ifEmpty {
                    previous.firstOrNull { it.item.uri == track.uri }?.item?.artistUris.orEmpty()
                },
            )
        } else {
            track
        }

        // A replay on the same day moves the row to the top with the play
        // count bumped, instead of stacking a second row for the same song
        // under "Today" - the history is a per-day diary, not a play log.
        val replayIndex = previous.indexOfFirst { sameSong(it.item, track) && sameDay(it.playedAtMs, playedAtMs) }
        val next = if (replayIndex >= 0) {
            val replay = previous[replayIndex].copy(
                item = enriched,
                playedAtMs = playedAtMs,
                plays = previous[replayIndex].plays + 1,
            )
            (listOf(replay) + previous.filterIndexed { i, _ -> i != replayIndex }).take(LIMIT)
        } else {
            val previousPlays = previous.firstOrNull { sameSong(it.item, track) }?.plays ?: 0
            (listOf(PlayedTrack(enriched, playedAtMs, previousPlays + 1)) + previous).take(LIMIT)
        }

        write(context, next)

        return next
    }

    /**
     * Backfills album uri/name (and a missing cover) on recorded rows using
     * decorated track metadata, persists the result and returns the updated
     * history. Rows that already know their album are left untouched.
     */
    fun applyAlbums(context: Context, rows: Map<String, TrackRow>): List<PlayedTrack> {
        if (rows.isEmpty()) return all(context)
        val current = all(context)
        val updated = current.map { played ->
            val row = rows[played.item.uri] ?: return@map played
            played.copy(
                item = played.item.copy(
                    albumUri = played.item.albumUri.ifBlank { row.albumUri },
                    albumName = played.item.albumName.ifBlank { row.album },
                    imageUrl = played.item.imageUrl ?: row.imageUrl.takeIf { it.isNotBlank() },
                    artistUris = played.item.artistUris.ifEmpty { row.artistUris },
                )
            )
        }
        write(context, updated)
        return updated
    }

    /**
     * Wipes this account's whole listening diary. There is no undo and no
     * server copy: the rows only ever lived in this store, so the action is
     * final the moment it returns.
     */
    fun clear(context: Context): List<PlayedTrack> {
        prefs(context).edit().remove(keyFor(context)).apply()
        return emptyList()
    }

    /**
     * Two entries describe the same song when they share the track URI, or
     * when their title and artist match — re-releases and regional variants
     * of a song carry different URIs but identical metadata.
     */
    private fun sameSong(a: TrackItem, b: TrackItem): Boolean {
        if (a.uri.isNotEmpty() && a.uri == b.uri) return true
        return a.title.trim().equals(b.title.trim(), ignoreCase = true) &&
                a.artist.trim().equals(b.artist.trim(), ignoreCase = true)
    }

    /**
     * A replay belongs to the day it was replayed on: the history keeps the
     * yesterday row and adds a today row instead of moving the old one.
     */
    private fun sameDay(aMs: Long, bMs: Long): Boolean {
        if (aMs <= 0L || bMs <= 0L) return true
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = aMs
        val a = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = bMs
        val b = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        return a == b
    }

    private fun write(
        context: Context,
        entries: List<PlayedTrack>,
    ) {
        val array = JSONArray()

        entries.forEach { played ->
            array.put(
                JSONObject()
                    .put("uri", played.item.uri)
                    .put("title", played.item.title)
                    .put("artist", played.item.artist)
                    .put("image", played.item.imageUrl.orEmpty())
                    .put("albumUri", played.item.albumUri)
                    .put("albumName", played.item.albumName)
                    .put("artistUri", played.item.artistUri)
                    .put("artistUris", JSONArray(played.item.artistUris))
                    .put("explicit", played.item.isExplicit)
                    .put("durationMs", played.item.durationMs)
                    .put("at", played.playedAtMs)
                    .put("plays", played.plays)
            )
        }

        prefs(context)
            .edit()
            .putString(keyFor(context), array.toString())
            .apply()
    }

    private fun prefs(context: Context) = AppPrefs.prefs(context, PREFS)
}