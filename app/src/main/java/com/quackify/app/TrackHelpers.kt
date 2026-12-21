package com.quackify.app

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.quackify.app.search.decorateSearchTracks
import com.quackify.backend.api.Browse
import com.quackify.backend.api.HomeFeed
import com.quackify.backend.api.Library
import com.quackify.backend.api.Podcasts
import com.quackify.backend.api.Profile
import com.quackify.backend.api.Search
import com.quackify.backend.api.Settings
import com.quackify.backend.api.WhatsNew
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.Net
import com.quackify.backend.core.net.Pathfinder
import com.quackify.backend.core.webview.SilentTokenRefresh
import com.quackify.backend.library.Krespot
import com.quackify.backend.library.PlaylistSource
import com.quackify.backend.library.TrackSource
import com.quackify.backend.model.AlbumDetail
import com.quackify.backend.model.ArtistDetail
import com.quackify.backend.model.BrowseCard
import com.quackify.backend.model.BrowsePage
import com.quackify.backend.model.Credits
import com.quackify.backend.model.EpisodeDetail
import com.quackify.backend.model.HomeChip
import com.quackify.backend.model.HomeSection
import com.quackify.backend.model.PlaylistChoice
import com.quackify.backend.model.ProfileContext
import com.quackify.backend.model.ProfileTopContent
import com.quackify.backend.model.ProfileUser
import com.quackify.backend.model.SearchHit
import com.quackify.backend.model.SearchKind
import com.quackify.backend.model.SearchResults
import com.quackify.backend.model.ShelfItem
import com.quackify.backend.model.ShelfKind
import com.quackify.backend.model.ShowDetail
import com.quackify.backend.model.TrackLyrics
import com.quackify.backend.model.TrackRow
import com.quackify.backend.model.UserProfile
import com.quackify.compose.format.formatCount
import com.quackify.compose.format.parseHexColor
import com.quackify.compose.home.toArtistRelease
import com.quackify.compose.home.toFavoriteArtistsShelf
import com.quackify.compose.home.toQuickAccess
import com.quackify.compose.home.toQuickAccessFallback
import com.quackify.compose.home.toRecentlyPlayedShelf
import com.quackify.compose.home.toShelves
import com.quackify.compose.home.toTrackItem
import com.quackify.compose.library.LibraryItem
import com.quackify.compose.library.LibraryItemType
import com.quackify.compose.player.TimeSyncedLyric
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.screens.ArtistRelease
import com.quackify.compose.screens.CategoryRecommendationItem
import com.quackify.compose.screens.CategoryShelf
import com.quackify.compose.screens.EncoreNotification
import com.quackify.compose.screens.HistoryStats
import com.quackify.compose.screens.LoginScreen
import com.quackify.compose.screens.PathfinderCaptureScreen
import com.quackify.compose.screens.PopularTrack
import com.quackify.compose.screens.ProfileContextCard
import com.quackify.compose.screens.SettingsLocks
import com.quackify.compose.screens.SettingsSwitches
import com.quackify.compose.search.SearchHistoryItem
import com.quackify.compose.shell.EncoreAppShell
import com.quackify.compose.shell.PlaylistEditDraft
import com.quackify.compose.shell.ShellDeepLink
import com.quackify.compose.theme.EncoreAppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import com.quackify.backend.core.util.runSuspendCatching



private val log = Logs.of(Logs.Module.MAIN)

internal suspend fun decorateSearchTracks(
    context: android.content.Context,
    results: com.quackify.backend.model.SearchResults,
): com.quackify.backend.model.SearchResults {
    fun thin(hit: com.quackify.backend.model.SearchHit) =
        hit.kind == com.quackify.backend.model.SearchKind.TRACK &&
                (hit.imageUrl.isBlank() || hit.subtitle.isBlank())
    val missing = (listOfNotNull(results.top) + results.tracks)
        .filter(::thin)
        .map { it.uri }
        .distinct()
    if (missing.isEmpty()) return results
    val rows = runSuspendCatching {
        com.quackify.backend.library.TrackSource.decorate(context, missing)
    }.getOrDefault(emptyMap())
    if (rows.isEmpty()) return results
    fun fill(hit: com.quackify.backend.model.SearchHit): com.quackify.backend.model.SearchHit {
        val row = rows[hit.uri] ?: return hit
        return hit.copy(
            subtitle = hit.subtitle.ifBlank { row.artists },
            imageUrl = hit.imageUrl.ifBlank { row.imageUrl },
            durationMs = row.durationMs.takeIf { it > 0L } ?: hit.durationMs,
            explicit = hit.explicit || row.explicit,
        )
    }
    return results.copy(
        top = results.top?.let(::fill),
        tracks = results.tracks.map(::fill),
    )
}

internal const val FAVORITE_ARTIST_LIMIT = 10

internal const val PLAYLIST_PREFETCH_ROWS = 8

internal data class ArtistStanding(
    val plays: Int,
    val lastPlayedAtMs: Long,
    val latestTrack: TrackItem,
)

/**
 * The history's favorite artists: every artist uri ranked by total plays,
 * the most recent play breaking ties. Each artist is represented by its
 * newest track so the shelf card carries a cover.
 */
internal fun favoriteArtistsOf(history: List<PlayedTrack>): List<TrackItem> =
    history
        .filter { it.item.artistUri.startsWith("spotify:artist:") && it.item.artist.isNotBlank() }
        .groupBy { it.item.artistUri }
        .values
        .map { plays ->
            ArtistStanding(
                plays = plays.sumOf { it.plays },
                lastPlayedAtMs = plays.maxOf { it.playedAtMs },
                latestTrack = plays.maxByOrNull { it.playedAtMs }!!.item,
            )
        }
        .sortedWith(compareByDescending<ArtistStanding> { it.plays }.thenByDescending { it.lastPlayedAtMs })
        .take(FAVORITE_ARTIST_LIMIT)
        .map { it.latestTrack }

internal const val PROFILE_CONTEXT_LIMIT = 12

/**
 * The recently-played feed only carries context uris, so each entry is turned
 * into a displayable card: artists come straight from the profile response,
 * playlists and albums are resolved through their existing sources.
 */
internal suspend fun resolveProfileContexts(
    context: android.content.Context,
    profile: UserProfile?,
    contexts: List<ProfileContext>?,
): List<ProfileContextCard> {
    if (contexts.isNullOrEmpty()) return emptyList()
    val artistByUri = profile?.recentlyPlayedArtists?.associateBy { it.uri }.orEmpty()
    return contexts.take(PROFILE_CONTEXT_LIMIT).mapNotNull { entry ->
        when {
            entry.uri.startsWith("spotify:artist:") -> {
                val artist = artistByUri[entry.uri] ?: return@mapNotNull null
                ProfileContextCard(entry.uri, artist.name, "Artist", artist.imageUrl)
            }
            entry.uri.startsWith("spotify:playlist:") -> {
                val detail = runSuspendCatching {
                    Krespot.collections.collection(context, entry.uri)
                }.getOrNull() ?: return@mapNotNull null
                ProfileContextCard(entry.uri, detail.title, "Playlist", detail.imageUrl)
            }
            entry.uri.startsWith("spotify:album:") -> {
                val detail = runSuspendCatching {
                    Krespot.albums.album(context, entry.uri)
                }.getOrNull() ?: return@mapNotNull null
                ProfileContextCard(entry.uri, detail.title, detail.artists, detail.imageUrl)
            }
            else -> null
        }
    }
}

/** How a whole-artist playthrough walks the discography. */
enum class ArtistPlayAllOrder(internal val key: String) {
    NEWEST_FIRST("newest"),
    MOST_POPULAR("popular");

    internal companion object {
        fun fromKey(key: String?): ArtistPlayAllOrder =
            entries.firstOrNull { it.key == key } ?: NEWEST_FIRST
    }
}

/**
 * Flattens an artist's discography — albums, singles and EPs alike — into one
 * track queue. [order] NEWEST_FIRST walks the releases newest to oldest and
 * keeps each release's own track order; MOST_POPULAR sorts the releases by
 * how many plays their tracks carry (the same signal the artist page sorts
 * its popular list by) and still keeps the tracks inside a release together.
 * Pagination walks every discography page so a long career is not cut off
 * after the first 20 releases.
 */
internal suspend fun buildArtistPlayAllQueue(
    context: Context,
    artistUri: String,
    order: ArtistPlayAllOrder,
): List<String> {
    if (!artistUri.startsWith("spotify:artist:")) return emptyList()
    val releases = ArrayList<ShelfItem>()
    var offset = 0
    while (true) {
        val page = runSuspendCatching {
            Krespot.artists.discography(context, artistUri, "all", offset = offset)
        }.getOrNull() ?: break
        if (page.fetched <= 0) break
        releases += page.rows
        if (!page.hasMore) break
        offset += page.fetched
    }
    // Fetched once, reused by both the popularity scoring and the queue
    // building: one album round-trip per release, not two.
    val albumByUri = HashMap<String, AlbumDetail?>(releases.size)
    suspend fun albumOf(uri: String): AlbumDetail? =
        albumByUri.getOrPut(uri) {
            runSuspendCatching { Krespot.albums.album(context, uri) }.getOrNull()
        }
    val ordered = when (order) {
        ArtistPlayAllOrder.NEWEST_FIRST -> releases
        ArtistPlayAllOrder.MOST_POPULAR -> {
            // Playcount lives on the track rows, so score each release by the
            // total plays of the tracks it carries; releases with no play
            // data keep the newest-first relative order.
            val scored = releases.map { release ->
                val plays = albumOf(release.uri)?.tracks?.sumOf { it.plays } ?: 0L
                release to plays
            }
            val newestRank = releases.withIndex().associate { (i, r) -> r.uri to i }
            scored.sortedWith(
                compareByDescending<Pair<ShelfItem, Long>> { it.second }
                    .thenBy { newestRank[it.first.uri] ?: Int.MAX_VALUE }
            ).map { it.first }
        }
    }
    val queue = ArrayList<String>(ordered.size * 10)
    for (release in ordered) {
        if (!release.uri.startsWith("spotify:album:")) continue
        val detail = albumOf(release.uri) ?: continue
        for (track in detail.tracks) {
            if (track.uri.isNotBlank()) queue += track.uri
        }
    }
    return queue.distinct()
}

internal suspend fun withSavedStates(context: Context, rows: List<TrackItem>): List<TrackItem> {
    val uris = rows.map { it.uri }.filter { it.isNotBlank() }
    if (uris.isEmpty()) return rows
    val liked = Library.saved(context, uris)
    return rows.map { it.copy(saved = it.uri in liked) }
}

internal suspend fun withSavedPopularTracks(context: Context, rows: List<PopularTrack>): List<PopularTrack> {
    val uris = rows.map { it.track.uri }.filter { it.isNotBlank() }
    if (uris.isEmpty()) return rows
    val liked = Library.saved(context, uris)
    return rows.map { popTrack ->
        popTrack.copy(track = popTrack.track.copy(saved = popTrack.track.uri in liked))
    }
}

internal suspend fun buildPlaylistRecommendations(
    context: Context,
    tracks: List<TrackItem>,
    inPlaylist: Set<String>,
): List<TrackItem> {
    val seedArtists = if (inPlaylist.isNotEmpty()) {
        tracks
            .filter { it.artistUri.startsWith("spotify:artist:") }
            .groupingBy { it.artistUri }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(6)
            .map { it.key }
            .shuffled()
            .take(3)
    } else {
        val candidateArtists = LinkedHashSet<String>()
        val likedDetail = Krespot.collections.collection(context, "spotify:user:@me:collection")
        likedDetail?.tracks?.forEach { t ->
            if (t.artistUri.startsWith("spotify:artist:")) candidateArtists.add(t.artistUri)
        }
        if (candidateArtists.size < 5) {
            val libraryPage = Krespot.library.page(context)
            libraryPage?.items?.forEach { item ->
                if (item.uri.startsWith("spotify:artist:")) {
                    candidateArtists.add(item.uri)
                }
            }
        }
        if (candidateArtists.isNotEmpty()) {
            candidateArtists.shuffled().take(4)
        } else {
            listOf(
                "spotify:artist:4YRxDV8wJFPHPTeXepOstw",
                "spotify:artist:3g2kUQ6tHLLbmkV7T4GPdf",
                "spotify:artist:246dkjvS1zLTtiykYqq8Gv"
            )
        }
    }
    val picks = LinkedHashMap<String, TrackItem>()
    for (artist in seedArtists.distinct()) {
        val rows = Krespot.artists.recommendationTracks(context, artist)
        for (row in rows) {
            if (row.uri in inPlaylist || picks.containsKey(row.uri)) continue
            picks[row.uri] = row.toTrackItem()
            if (picks.size >= 10) break
        }
        if (picks.size >= 10) break
    }
    log.i("recommended ${picks.size} client track(s) from ${seedArtists.size} artist(s)")
    return picks.values.toList()
}

internal data class ArtistLoad(
    val detail: ArtistDetail?,
    val tracks: List<PopularTrack>,
    val releases: List<ArtistRelease>,
    val listeners: String?,
    val followed: Boolean?,
)

internal suspend fun loadArtistDetail(context: Context, uri: String): ArtistLoad {
    val detail = Krespot.artists.artist(context, uri)
    var releaseRows = detail?.releases.orEmpty()
    if (releaseRows.isEmpty()) {
        releaseRows = Krespot.artists.discography(context, uri, "all")?.rows.orEmpty()
    }
    val inLibrary = Library.saved(context, listOf(uri))
    return ArtistLoad(
        detail = detail,
        tracks = popularTracks(context, uri, detail?.topTracks.orEmpty()),
        releases = releaseRows.map { it.toArtistRelease() },
        listeners = detail?.monthlyListeners?.takeIf { it > 0L }?.let { formatCount(it) },
        followed = if (inLibrary.isEmpty()) detail?.saved == true else uri in inLibrary,
    )
}

private fun TrackRow.toPopularTrack(): PopularTrack {
    val countFormatted = if (plays > 0L) {
        java.text.NumberFormat.getNumberInstance(java.util.Locale.US).format(plays)
    } else ""
    return PopularTrack(toTrackItem(), countFormatted)
}

private suspend fun popularTracks(
    context: Context,
    artistUri: String,
    top: List<TrackRow>,
): List<PopularTrack> {
    val topByUri = top.associateBy { it.uri }
    val order = runSuspendCatching { Krespot.artists.popularTrackUris(context, artistUri) }
        .getOrDefault(emptyList())
    if (order.isEmpty()) return top.map { it.toPopularTrack() }
    val missing = order.filterNot { topByUri.containsKey(it) }
    val decorated = if (missing.isEmpty()) emptyMap() else {
        runSuspendCatching { TrackSource.decorate(context, missing) }.getOrDefault(emptyMap())
    }
    val rows = order.mapNotNull { uri -> topByUri[uri] ?: decorated[uri] }
        .filter { it.title.isNotBlank() }
    if (rows.size < top.size) return top.map { it.toPopularTrack() }
    return rows.map { it.toPopularTrack() }
}
