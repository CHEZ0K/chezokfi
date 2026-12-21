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

package com.quackify.backend.api

import android.content.Context
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.model.*
import org.json.JSONArray
import org.json.JSONObject
import com.quackify.backend.core.net.GraphQl
import com.quackify.backend.core.net.Pathfinder
import com.quackify.backend.core.net.plainText
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.SEARCH)

object Search {

    const val OP_RESULTS = "searchTopResultsList"
    const val OP_SUGGESTIONS = "searchSuggestions"
    const val OP_RECENT = "recentSearches"
    const val OP_SAVE_RECENT = "saveRecentSearches"
    const val OP_REMOVE_RECENT = "removeRecentSearches"

    private const val SEARCH_URI_PREFIX = "spotify:search:"

    fun searchUriOf(query: String): String =
        SEARCH_URI_PREFIX + java.net.URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")

    fun queryOfSearchUri(uri: String): String =
        runSuspendCatching {
            java.net.URLDecoder.decode(uri.substringAfter(SEARCH_URI_PREFIX), "UTF-8")
        }.getOrDefault("")

    private const val FULL_LIMIT = 50
    private const val SUGGEST_LIMIT = 16
    private const val RECENT_LIMIT = 10

    private fun sectionFilters(): JSONArray = JSONArray().put("GENERIC").put("VIDEO_CONTENT")

    suspend fun query(context: Context, term: String, limit: Int = FULL_LIMIT): SearchResults? {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return null
        val json = call(context, OP_RESULTS, variables(trimmed, limit, prefix = false)) ?: return null
        val results = withResolvedUsers(context, parseResults(json, trimmed), trimmed)
        log.i("search '$trimmed' tracks=${results.tracks.size} artists=${results.artists.size} " +
                "albums=${results.albums.size} playlists=${results.playlists.size} " +
                "sections=${results.sections.map { "${it.title}(${it.items.size})" }} " +
                "chips=${results.chips} totals=${results.totals}"
        )
        return results
    }

    suspend fun suggest(context: Context, term: String, limit: Int = SUGGEST_LIMIT): List<SearchHit> {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return emptyList()
        val json = call(context, OP_SUGGESTIONS, suggestionVariables(trimmed, limit)) ?: return emptyList()
        val hits = withResolvedUserHits(context, trimmed, topHits(json).take(limit))
        // The library flags ride the caller's single combined lookup: marking
        // them here parked the suggestions behind an extra round trip.
        log.i("suggest '$trimmed' -> ${hits.size} hits " +
                "queries=${hits.count { it.kind == SearchKind.QUERY }} " +
                "entities=${hits.count { it.kind != SearchKind.QUERY }} " +
                hits.map { it.title }.take(4)
        )
        return hits
    }

    private val SECTION_OPS = mapOf(
        SearchKind.TRACK to Triple("searchTracks", "tracksV2", 20),
        SearchKind.ARTIST to Triple("searchArtists", "artists", 30),
        SearchKind.ALBUM to Triple("searchAlbums", "albumsV2", 30),
        SearchKind.PLAYLIST to Triple("searchPlaylists", "playlists", 30),
        SearchKind.USER to Triple("searchUsers", "users", 30),
        SearchKind.EPISODE to Triple("searchFullEpisodes", "episodes", 30),
        SearchKind.SHOW to Triple("searchPodcasts", "podcasts", 30),
        SearchKind.GENRE to Triple("searchGenres", "genres", 30),
    )

    suspend fun section(context: Context, kind: SearchKind, term: String, offset: Int = 0): List<SearchHit> {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return emptyList()
        val spec = SECTION_OPS[kind] ?: return emptyList()
        val variables = JSONObject()
            .put("includePreReleases", false)
            .put("includeAlbumPreReleases", false)
            .put("numberOfTopResults", 20)
            .put("searchTerm", trimmed)
            .put("offset", offset)
            .put("limit", spec.third)
            .put("includeAuthors", true)
            .put("includeEpisodeContentRatingsV2", true)
            .toString()
        val json = call(context, spec.first, variables) ?: return emptyList()
        val items = searchV2(json)?.optJSONObject(spec.second)?.optJSONArray("items") ?: return emptyList()
        val hits = (0 until items.length()).mapNotNull { hit(items.optJSONObject(it)) }
        val saved = Library.saved(context, hits.map { it.uri })
        log.i("section ${spec.first} '$trimmed' offset=$offset -> ${hits.size} hits, ${saved.size} saved"
        )
        if (saved.isEmpty()) return hits
        return hits.map { if (it.uri in saved) it.copy(saved = true) else it }
    }

    suspend fun recent(context: Context): List<SearchHit> {
        val variables = JSONObject()
            .put("limit", RECENT_LIMIT)
            .put("includeAuthors", false)
            .put("includeEpisodeContentRatingsV2", false)
            .toString()
        val json = call(context, OP_RECENT, variables) ?: return emptyList()
        val items = json.optJSONObject("data")
            ?.optJSONObject("recentSearches")
            ?.optJSONObject("recentSearchesItems")
            ?.optJSONArray("items")
            ?: return emptyList()
        val hits = (0 until items.length()).mapNotNull { hit(items.optJSONObject(it)) }
        log.i("recent searches -> ${hits.size}")
        return hits
    }

    suspend fun saveRecent(context: Context, uris: List<String>): Boolean {
        val unique = uris.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return true
        val json = mutate(context, OP_SAVE_RECENT, JSONObject().put("uris", JSONArray(unique)))
            ?: return false
        val node = json.optJSONObject("data")?.optJSONObject("saveToRecentSearches")
        val ok = node != null && node.optString("__typename") != "GenericError"
        log.i("saveRecentSearches ${unique.size} uri(s) ok=$ok")
        return ok
    }

    suspend fun removeRecent(context: Context, uris: List<String>): Boolean {
        val unique = uris.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return true
        val json = mutate(context, OP_REMOVE_RECENT, JSONObject().put("uris", JSONArray(unique)))
            ?: return false
        val node = json.optJSONObject("data")?.optJSONObject("removeFromRecentSearches")
        val ok = node != null && node.optString("__typename") != "GenericError"
        log.i("removeRecentSearches ${unique.size} uri(s) ok=$ok")
        return ok
    }

    private suspend fun mutate(context: Context, operation: String, variables: JSONObject): JSONObject? {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) {
            log.w("$operation: no token")
            return null
        }
        return Pathfinder.queryPost(context, token, operation, variables.toString(), fallbackToGet = false)
    }

    private suspend fun call(context: Context, operation: String, variables: String): JSONObject? {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) {
            log.w("$operation: no token")
            return null
        }
        return Pathfinder.queryPost(context, token, operation, variables)
    }

    private fun variables(term: String, limit: Int, prefix: Boolean): String = JSONObject()
        .put("query", term)
        .put("limit", limit)
        .put("offset", 0)
        .put("numberOfTopResults", limit)
        .put("includeArtistHasConcertsField", false)
        .put("includeAuthors", true)
        .put("includePreReleases", true)
        .put("includeAlbumPreReleases", false)
        .put("includeEpisodeContentRatingsV2", true)
        .put("isPrefix", if (prefix) true else JSONObject.NULL)
        .put("sectionFilters", sectionFilters())
        .toString()

    private fun suggestionVariables(term: String, limit: Int): String = JSONObject()
        .put("query", term)
        .put("limit", limit)
        .put("numberOfTopResults", limit)
        .put("offset", 0)
        .put("includeAuthors", true)
        .put("includeAlbumPreReleases", true)
        .put("includeEpisodeContentRatingsV2", true)
        .toString()

    /**
     * The ranked answer and the suggestion drop name users with the bare account
     * id as the title. The dedicated users search returns the display name and
     * avatar, so one extra call patches every user row before it reaches the UI.
     */
    private suspend fun withResolvedUsers(context: Context, results: SearchResults, term: String): SearchResults {
        fun unresolved(hit: SearchHit) =
            hit.kind == SearchKind.USER && (looksLikeRawId(hit) || hit.imageUrl.isBlank())
        val all = listOfNotNull(results.top) + results.tracks + results.artists + results.albums +
            results.playlists + results.others + results.sections.flatMap { it.items }
        if (all.none(::unresolved)) return results
        val rich = userHitsByUri(context, term)
        if (rich.isEmpty()) return results
        fun fill(hit: SearchHit): SearchHit {
            if (hit.kind != SearchKind.USER) return hit
            val resolved = rich[hit.uri] ?: return hit
            return hit.copy(
                title = if (looksLikeRawId(hit)) resolved.title else hit.title,
                subtitle = hit.subtitle.ifBlank { resolved.subtitle },
                imageUrl = hit.imageUrl.ifBlank { resolved.imageUrl },
            )
        }
        return results.copy(
            top = results.top?.let(::fill),
            tracks = results.tracks.map(::fill),
            artists = results.artists.map(::fill),
            albums = results.albums.map(::fill),
            playlists = results.playlists.map(::fill),
            others = results.others.map(::fill),
            sections = results.sections.map { section ->
                section.copy(items = section.items.map(::fill))
            },
        )
    }

    private suspend fun withResolvedUserHits(
        context: Context,
        term: String,
        hits: List<SearchHit>,
    ): List<SearchHit> {
        if (hits.none { it.kind == SearchKind.USER && (looksLikeRawId(it) || it.imageUrl.isBlank()) }) return hits
        val rich = userHitsByUri(context, term)
        if (rich.isEmpty()) return hits
        return hits.map { hit ->
            if (hit.kind != SearchKind.USER) return@map hit
            val resolved = rich[hit.uri] ?: return@map hit
            hit.copy(
                title = if (looksLikeRawId(hit)) resolved.title else hit.title,
                subtitle = hit.subtitle.ifBlank { resolved.subtitle },
                imageUrl = hit.imageUrl.ifBlank { resolved.imageUrl },
            )
        }
    }

    private class UsersCacheEntry(val term: String, val at: Long, val hits: Map<String, SearchHit>)

    @Volatile private var usersCache: UsersCacheEntry? = null

    private suspend fun userHitsByUri(context: Context, term: String): Map<String, SearchHit> {
        val key = term.trim().lowercase()
        val now = System.currentTimeMillis()
        usersCache?.let { cached ->
            if (cached.term == key && now - cached.at < 60_000L) return cached.hits
        }
        val hits = runSuspendCatching { section(context, SearchKind.USER, term) }.getOrDefault(emptyList())
            .filter { it.kind == SearchKind.USER && it.uri.isNotBlank() }
            .associateBy { it.uri }
        usersCache = UsersCacheEntry(key, now, hits)
        log.i("resolved ${hits.size} user hit(s) for '$key'")
        return hits
    }

    private fun looksLikeRawId(hit: SearchHit): Boolean {
        val id = hit.uri.substringAfterLast(':')
        return hit.title.isBlank() || hit.title.equals(id, ignoreCase = true)
    }

    private fun searchV2(json: JSONObject): JSONObject? =
        json.optJSONObject("data")?.optJSONObject("searchV2")

    private fun parseResults(json: JSONObject, term: String): SearchResults {
        val search = searchV2(json)
        val hits = topHits(json).filter { it.kind != SearchKind.QUERY }
        val totals = LinkedHashMap<SearchKind, Int>()
        if (search != null) {
            COUNT_FIELDS.forEach { (field, kind) ->
                val count = search.optJSONObject(field)?.optInt("totalCount", 0) ?: 0
                if (count > 0) totals[kind] = count
            }
        }
        val sections = topSections(json)
        val chips = chipsOf(search, sections, hits)
        val sectionTracks = sectionHits(search, "tracksV2")
        val sectionArtists = sectionHits(search, "artists")
        val sectionAlbums = sectionHits(search, "albumsV2")
        val sectionPlaylists = sectionHits(search, "playlists")
        return SearchResults(
            query = term,
            top = hits.firstOrNull(),
            tracks = merge(sectionTracks, hits, SearchKind.TRACK),
            artists = merge(sectionArtists, hits, SearchKind.ARTIST),
            albums = merge(sectionAlbums, hits, SearchKind.ALBUM),
            playlists = merge(sectionPlaylists, hits, SearchKind.PLAYLIST),
            others = hits.filter {
                it.kind != SearchKind.TRACK && it.kind != SearchKind.ARTIST &&
                    it.kind != SearchKind.ALBUM && it.kind != SearchKind.PLAYLIST
            },
            sections = sections,
            totals = totals,
            chips = chips,
        )
    }

    /** Rows of one searchV2 section, each a full entity. */
    private fun sectionHits(search: JSONObject?, field: String): List<SearchHit> {
        val items = search?.optJSONObject(field)?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { hit(items.optJSONObject(it)) }
    }

    /** Section rows first, then any top-result row the section did not name. */
    private fun merge(
        section: List<SearchHit>,
        hits: List<SearchHit>,
        kind: SearchKind,
    ): List<SearchHit> {
        val ranked = hits.filter { it.kind == kind }
        if (section.isEmpty()) return ranked
        val seen = section.mapTo(HashSet()) { it.uri }
        return section + ranked.filterNot { it.uri in seen }
    }

    private val COUNT_FIELDS = listOf(
        "tracksV2" to SearchKind.TRACK,
        "artists" to SearchKind.ARTIST,
        "albumsV2" to SearchKind.ALBUM,
        "playlists" to SearchKind.PLAYLIST,
        "users" to SearchKind.USER,
        "episodes" to SearchKind.EPISODE,
        "podcasts" to SearchKind.SHOW,
        "genres" to SearchKind.GENRE,
    )

    private val CHIP_SPEC = mapOf(
        "TRACKS" to (SearchKind.TRACK to "tracksV2"),
        "VIDEOS" to (SearchKind.TRACK to ""),
        "ARTISTS" to (SearchKind.ARTIST to "artists"),
        "ALBUMS" to (SearchKind.ALBUM to "albumsV2"),
        "PLAYLISTS" to (SearchKind.PLAYLIST to "playlists"),
        "USERS" to (SearchKind.USER to "users"),
        "EPISODES" to (SearchKind.EPISODE to "episodes"),
        "PODCASTS" to (SearchKind.SHOW to "podcasts"),
        "GENRES" to (SearchKind.GENRE to "genres"),
    )

    private fun chipsOf(
        search: JSONObject?,
        sections: List<SearchSection>,
        hits: List<SearchHit>,
    ): List<SearchKind> {
        val hasVideo = hits.any { it.video } || sections.any { it.sectionType == "VIDEO_CONTENT" }
        val order = search?.optJSONObject("chipOrder")?.optJSONArray("items")
        if (order == null) {
            val fallback = LinkedHashSet<SearchKind>()
            hits.mapTo(fallback) { it.kind }
            sections.forEach { section -> section.items.mapTo(fallback) { it.kind } }
            return fallback.filter { it != SearchKind.QUERY }
        }
        val out = LinkedHashSet<SearchKind>()
        for (i in 0 until order.length()) {
            val name = order.optJSONObject(i)?.optString("typeName").orEmpty()
            val spec = CHIP_SPEC[name] ?: continue
            if (spec.first == SearchKind.UNKNOWN) continue
            val present = if (name == "VIDEOS") {
                hasVideo
            } else {
                (search.optJSONObject(spec.second)?.optInt("totalCount", 0) ?: 0) > 0
            }
            if (present) out += spec.first
        }
        return out.toList()
    }

    private fun topHits(json: JSONObject): List<SearchHit> {
        val items = searchV2(json)
            ?.optJSONObject("topResultsV2")
            ?.optJSONArray("itemsV2")
            ?: return emptyList()
        return (0 until items.length()).mapNotNull { hit(items.optJSONObject(it)) }
    }

    private fun topSections(json: JSONObject): List<SearchSection> {
        val items = searchV2(json)
            ?.optJSONObject("topResultsV2")
            ?.optJSONArray("itemsV2")
            ?: return emptyList()
        val out = ArrayList<SearchSection>()
        for (i in 0 until items.length()) {
            val node = items.optJSONObject(i) ?: continue
            if (node.optString("__typename") != "SearchSectionEntity") continue
            val data = node.optJSONObject("data") ?: continue
            val nested = data.optJSONArray("items") ?: continue
            val hits = (0 until nested.length()).mapNotNull { hit(nested.optJSONObject(it)) }
            if (hits.isEmpty()) continue
            out += SearchSection(
                title = data.optJSONObject("title")?.optString("transformedLabel").orEmpty().plainText(),
                sectionType = data.optString("sectionType"),
                attributionUri = data.optString("attributionUri"),
                items = hits,
            )
        }
        return out
    }

    private fun hit(node: JSONObject?): SearchHit? {
        if (node == null) return null
        val wrapper = node.optJSONObject("item") ?: node
        autoCompleteHit(wrapper)?.let { return it }
        val unknownUri = wrapper.optString("_uri")
        if (unknownUri.startsWith(SEARCH_URI_PREFIX)) {
            val text = queryOfSearchUri(unknownUri)
            if (text.isNotBlank()) {
                return SearchHit(kind = SearchKind.QUERY, uri = unknownUri, title = text, subtitle = "")
            }
        }
        val data = wrapper.optJSONObject("data") ?: return null
        val uri = data.optString("uri")
        if (uri.isBlank()) return null
        val parsed = when {
            uri.startsWith("spotify:track:") -> track(data)
            uri.startsWith("spotify:album:") -> album(data)
            uri.startsWith("spotify:artist:") -> artist(data)
            uri.startsWith("spotify:playlist:") -> playlist(data)
            uri.startsWith("spotify:episode:") -> episode(data)
            uri.startsWith("spotify:show:") -> show(data)
            uri.startsWith("spotify:user:") -> user(data)
            else -> null
        }
        return parsed?.let { it.copy(title = it.title.plainText(), subtitle = it.subtitle.plainText()) }
    }

    private fun autoCompleteHit(wrapper: JSONObject): SearchHit? {
        val payload = autoCompletePayload(wrapper) ?: return null
        val text = payload.optString("text")
        if (text.isBlank()) return null
        return SearchHit(
            kind = SearchKind.QUERY,
            uri = payload.optString("uri"),
            title = text.plainText(),
            subtitle = "",
        )
    }

    private fun autoCompletePayload(wrapper: JSONObject): JSONObject? {
        if (wrapper.optString("__typename") == "SearchAutoCompleteEntity") {
            return wrapper.optJSONObject("data")
        }
        val data = wrapper.optJSONObject("data") ?: return null
        if (data.optString("__typename") != "SearchAutoCompleteEntity") return null
        return data.optJSONObject("data") ?: data
    }

    private fun track(data: JSONObject): SearchHit? {
        val album = data.optJSONObject("albumOfTrack")
        val artists = GraphQl.artistNames(data)
        val title = data.optString("name")
        if (title.isBlank()) return null
        val video = data.optString("trackMediaType") == "VIDEO"
        val wide = data.optJSONObject("visualIdentity")
            ?.optJSONObject("sixteenByNineCoverImage")
            ?.optJSONObject("image")
            ?.optJSONObject("data")
        return SearchHit(
            kind = SearchKind.TRACK,
            uri = data.optString("uri"),
            title = title,
            subtitle = if (artists.isBlank()) album?.optString("name").orEmpty() else artists,
            imageUrl = if (video) GraphQl.largestSource(wide) else GraphQl.entityImage(album),
            colorHex = GraphQl.entityColor(album),
            durationMs = data.optJSONObject("duration")?.optLong("totalMilliseconds", 0L) ?: 0L,
            explicit = data.optJSONObject("contentRating")?.optString("label") == "EXPLICIT",
            video = video,
            albumUri = album?.optString("uri").orEmpty(),
            artistUri = GraphQl.artistUri(data),
            albumName = album?.optString("name").orEmpty(),
        )
    }

    private fun album(data: JSONObject): SearchHit? {
        val title = data.optString("name")
        if (title.isBlank()) return null
        return SearchHit(
            kind = SearchKind.ALBUM,
            uri = data.optString("uri"),
            title = title,
            subtitle = GraphQl.artistNames(data),
            imageUrl = GraphQl.entityImage(data),
            colorHex = GraphQl.entityColor(data),
        )
    }

    private fun artist(data: JSONObject): SearchHit? {
        val name = data.optJSONObject("profile")?.optString("name").orEmpty()
        if (name.isBlank()) return null
        return SearchHit(
            kind = SearchKind.ARTIST,
            uri = data.optString("uri"),
            title = name,
            subtitle = "Artist",
            imageUrl = GraphQl.entityImage(data),
            colorHex = GraphQl.entityColor(data),
        )
    }

    private fun playlist(data: JSONObject): SearchHit? {
        val title = data.optString("name")
        if (title.isBlank()) return null
        val owner = data.optJSONObject("ownerV2")
            ?.optJSONObject("data")
            ?.optString("name")
            .orEmpty()
        return SearchHit(
            kind = SearchKind.PLAYLIST,
            uri = data.optString("uri"),
            title = title,
            subtitle = owner,
            imageUrl = GraphQl.entityImage(data),
            colorHex = GraphQl.entityColor(data),
        )
    }

    private fun episode(data: JSONObject): SearchHit? {
        val title = data.optString("name")
        if (title.isBlank()) return null
        val showName = data.optJSONObject("podcastV2")
            ?.optJSONObject("data")
            ?.optString("name")
            .orEmpty()
        return SearchHit(
            kind = SearchKind.EPISODE,
            uri = data.optString("uri"),
            title = title,
            subtitle = showName,
            imageUrl = GraphQl.entityImage(data),
            colorHex = GraphQl.entityColor(data),
            durationMs = data.optJSONObject("duration")?.optLong("totalMilliseconds", 0L) ?: 0L,
        )
    }

    private fun show(data: JSONObject): SearchHit? {
        val title = data.optString("name")
        if (title.isBlank()) return null
        return SearchHit(
            kind = SearchKind.SHOW,
            uri = data.optString("uri"),
            title = title,
            subtitle = data.optJSONObject("publisher")?.optString("name").orEmpty(),
            imageUrl = GraphQl.entityImage(data),
            colorHex = GraphQl.entityColor(data),
        )
    }

    private fun user(data: JSONObject): SearchHit? {
        val uri = data.optString("uri")
        if (uri.isBlank()) return null
        val title = data.optString("displayName")
            .ifBlank { data.optString("name") }
            .ifBlank { data.optString("username") }
        if (title.isBlank()) return null
        return SearchHit(
            kind = SearchKind.USER,
            uri = uri,
            title = title,
            subtitle = "Profile",
            imageUrl = GraphQl.largestSource(data.optJSONObject("avatar"))
                .ifBlank { GraphQl.largestSource(data.optJSONObject("image")) },
        )
    }
}
