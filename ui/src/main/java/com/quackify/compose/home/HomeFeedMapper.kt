package com.quackify.compose.home

import androidx.compose.ui.graphics.Color
import com.quackify.backend.api.HomeFeed
import com.quackify.backend.model.HomeItem
import com.quackify.backend.model.TrackRow
import com.quackify.backend.model.ShelfItem
import com.quackify.compose.bans.ArtistBans
import com.quackify.compose.format.parseHexColor
import com.quackify.compose.PodcastOptions
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.screens.ArtistRelease
import com.quackify.backend.model.HomeSection

private val FallbackCardColor = Color(0xFF535353)

private const val RECENT_SHELF_SIZE = 20

private const val QUICK_ACCESS_SIZE = 8

private const val LIKED_SONGS_URI = "spotify:collection:tracks"
private val LikedSongsColor = Color(0xFF5038A0)

private const val LOCAL_RECENT_SHELF_ID = "local:recently-played"
private const val LOCAL_FAVORITE_ARTISTS_SHELF_ID = "local:favorite-artists"

private fun colorOf(item: HomeItem): Color {
    val hex = item.colorHex
    if (hex.length != 7 || hex[0] != '#') return FallbackCardColor
    val rgb = hex.substring(1).toLongOrNull(16) ?: return FallbackCardColor
    return Color(0xFF000000L or rgb)
}

private fun tagOf(kind: String): String = when {
    kind.contains("Playlist", true) -> "PLAYLIST"
    kind.contains("Album", true) -> "ALBUM"
    kind.contains("Artist", true) -> "ARTIST"
    kind.contains("Episode", true) -> "EPISODE"
    kind.contains("Show", true) -> "SHOW"
    else -> kind.uppercase().take(12)
}

/** Podcast content, by uri or by the feed's own typename for it. */
fun isPodcastItem(item: HomeItem): Boolean =
    item.uri.startsWith("spotify:show:") || item.uri.startsWith("spotify:episode:") ||
        item.kind.contains("Episode", true) || item.kind.contains("Show", true) ||
        item.kind.contains("Podcast", true)

data class HomeShelf(
    val id: String,
    val title: String,
    val cards: List<RecommendationCard> = emptyList(),
    val artists: List<ArtistCardItem> = emptyList(),
    val grid: Boolean = false,
)

private fun HomeItem.toCard() = RecommendationCard(
    title = title,
    subtitle = subtitle.ifBlank { kind },
    coverColor = colorOf(this),
    uri = uri,
    imageUrl = imageUrl.takeIf { it.isNotBlank() },
    tag = tagOf(kind),
    caption = caption,
)

private fun List<HomeItem>.toCards(): List<RecommendationCard> =
    map { it.toCard() }.distinctBy { it.uri }

fun List<HomeSection>.toShelves(): List<HomeShelf> {
    val out = ArrayList<HomeShelf>()
    var run: MutableList<HomeItem>? = null
    var runIndex = -1
    for (raw in this) {
        // A banned artist has no place in the feed: blocking is how the
        // feed is supposed to clear them out for better ones. Podcast
        // cards hide with the music-only switch the same way, and a
        // section that is nothing else drops whole.
        val section = raw.copy(items = raw.items.filterNot {
            ArtistBans.isBanned(it.uri) || (PodcastOptions.hidden && isPodcastItem(it))
        })
        if (PodcastOptions.hidden && section.items.isEmpty() && raw.items.isNotEmpty()) continue
        if (section.kind == HomeFeed.SHORTS || section.kind == HomeFeed.RECENT) continue
        if (section.kind == HomeFeed.BASELINE) {
            if (section.items.isEmpty()) continue
            val open = run
            if (open == null) {
                val started = ArrayList(section.items)
                run = started
                runIndex = out.size
                out += HomeShelf(
                    id = "baseline:${section.id}",
                    title = "",
                    grid = true,
                    cards = started.toCards(),
                )
            } else {
                open += section.items
                val merged = open.distinctBy { it.uri.ifBlank { it.title } }
                out[runIndex] = out[runIndex].copy(cards = merged.toCards())
            }
            continue
        }
        run = null
        val cards = section.items.distinctBy { it.uri.ifBlank { it.title } }.toCards()
        if (cards.isEmpty()) continue
        val artistsOnly = section.items.all { tagOf(it.kind) == "ARTIST" }
        out += HomeShelf(
            id = section.id.ifBlank { "${section.title}:${section.kind}" },
            title = section.title,
            cards = if (artistsOnly) emptyList() else cards,
            artists = if (artistsOnly) {
                section.items.map { item ->
                    ArtistCardItem(
                        name = item.title,
                        color = colorOf(item),
                        uri = item.uri,
                        imageUrl = item.imageUrl.takeIf { it.isNotBlank() },
                    )
                }
            } else {
                emptyList()
            },
        )
    }
    return out
}

fun List<HomeSection>.toQuickAccess(): List<QuickAccessItem> =
    firstOrNull { it.kind == HomeFeed.SHORTS }?.items
        ?.filterNot { PodcastOptions.hidden && isPodcastItem(it) }
        ?.map { item ->
            QuickAccessItem(
                title = item.title,
                coverColor = colorOf(item),
                uri = item.uri,
                imageUrl = item.imageUrl.takeIf { it.isNotBlank() },
            )
        }.orEmpty()

fun List<TrackItem>.toQuickAccessFallback(
    likedSongsTitle: String,
    episodeProgress: (String) -> Float? = { null },
): List<QuickAccessItem> {
    val artists = LinkedHashMap<String, TrackItem>()
    for (track in this) {
        val uri = track.artistUri
        if (!uri.startsWith("spotify:artist:")) continue
        if (track.artist.isBlank() || uri in artists) continue
        artists[uri] = track
    }
    val out = ArrayList<QuickAccessItem>(QUICK_ACCESS_SIZE)
    out += QuickAccessItem(
        title = likedSongsTitle,
        coverColor = LikedSongsColor,
        uri = LIKED_SONGS_URI,
    )
    for ((uri, track) in artists) {
        if (out.size >= QUICK_ACCESS_SIZE) break
        out += QuickAccessItem(
            title = track.artist.substringBefore(", "),
            coverColor = FallbackCardColor,
            uri = uri,
            imageUrl = track.imageUrl,
        )
    }
    // A half-heard episode from the diary carries its heard share with it —
    // unless the listener asked for a music-only app.
    if (!PodcastOptions.hidden) {
        for (track in asSequence().distinctBy { it.uri }) {
            if (out.size >= QUICK_ACCESS_SIZE) break
            if (!track.uri.startsWith("spotify:episode:")) continue
            val fraction = episodeProgress(track.uri) ?: continue
            out += QuickAccessItem(
                title = track.title,
                coverColor = FallbackCardColor,
                uri = track.uri,
                imageUrl = track.imageUrl,
                progress = fraction,
            )
        }
    }
    return out
}

/** The listening history, newest distinct tracks first, as the home Recently played shelf. */
fun List<TrackItem>.toRecentlyPlayedShelf(
    title: String,
    episodeProgress: (String) -> Float? = { null },
): HomeShelf? {
    if (isEmpty()) return null
    // The music-only switch keeps episodes — history or not — off the shelf.
    val history = if (PodcastOptions.hidden) {
        filterNot { it.uri.startsWith("spotify:episode:") || it.uri.startsWith("spotify:show:") }
    } else {
        this
    }
    if (history.isEmpty()) return null
    return HomeShelf(
        id = LOCAL_RECENT_SHELF_ID,
        title = title,
        cards = history.distinctBy { it.uri }.take(RECENT_SHELF_SIZE).map { track ->
            RecommendationCard(
                title = track.title,
                subtitle = track.artist,
                coverColor = FallbackCardColor,
                uri = track.uri,
                imageUrl = track.imageUrl,
                tag = if (track.uri.startsWith("spotify:episode:")) "EPISODE" else "SONG",
                progress = if (track.uri.startsWith("spotify:episode:")) {
                    episodeProgress(track.uri)
                } else null,
            )
        },
    )
}

/** The history's favorite artists, each as its most recent track, as the home favorites shelf. */
fun List<TrackItem>.toFavoriteArtistsShelf(
    title: String,
    artistImages: Map<String, String> = emptyMap(),
    pendingImages: Set<String> = emptySet(),
): HomeShelf? {
    if (isEmpty()) return null
    return HomeShelf(
        id = LOCAL_FAVORITE_ARTISTS_SHELF_ID,
        title = title,
        artists = map { track ->
            ArtistCardItem(
                name = track.artist.substringBefore(", "),
                color = FallbackCardColor,
                uri = track.artistUri,
                imageUrl = artistImages[track.artistUri],
                imagePending = track.artistUri in pendingImages,
            )
        },
    )
}

fun TrackRow.toTrackItem(): TrackItem = TrackItem(
    title = title,
    artist = artists,
    isExplicit = explicit,
    uri = uri,
    uid = uid,
    imageUrl = imageUrl.takeIf { it.isNotBlank() },
    saved = saved,
    durationMs = durationMs,
    albumUri = albumUri,
    artistUri = artistUri,
    artistUris = artistUris,
    discNumber = discNumber,
    trackNumber = trackNumber,
    hasVideo = video,
    plays = plays,
    addedAt = addedAt,
    playable = playable,
)

fun ShelfItem.toArtistRelease(): ArtistRelease {
    val rawType = subtitle.substringAfter(" \u2022 ", "Album").trim()
    return ArtistRelease(
        title = title,
        year = subtitle.substringBefore(" \u2022 ").trim(),
        type = if (rawType.equals("Ep", ignoreCase = true)) "EP" else rawType,
        color = parseHexColor(colorHex) ?: Color(0xFF333333),
        imageUrl = imageUrl.takeIf { it.isNotBlank() },
        uri = uri
    )
}
