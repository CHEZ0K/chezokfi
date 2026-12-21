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

package com.quackify.backend.library

import android.content.Context
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.GraphQl
import com.quackify.backend.core.net.Pathfinder
import com.quackify.backend.core.net.plainText
import com.quackify.backend.model.CollectionDetail
import com.quackify.backend.model.PlaylistMember
import com.quackify.backend.model.SuggestedPlaylist
import com.quackify.backend.model.TrackPage
import com.quackify.backend.model.TrackRow
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.quackify.backend.core.net.plainText
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.COLLECTION)

internal const val LIKED_URI = "spotify:collection:tracks"
private const val LIKED_COVER = "https://misc.scdn.co/liked-songs/liked-songs-640.png"

object CollectionSource {

    private const val OP_LIKED = "fetchLibraryTracks"
    private const val OP_PLAYLIST = "fetchPlaylist"
    private const val OP_PLAYLIST_SECTION = "playlistSection"
    private const val SECTION_MIGHT_ALSO_LIKE = "spotify:section:0JQ5DAob0LgAOAm50K90Od"
    private val ADDED_AT_KEYS = listOf("addedAt", "added_at", "addedTimestamp", "timestamp")
    private val ISO_PATTERNS = listOf(
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
    )

    fun canonical(uri: String): String =
        if (uri.startsWith("spotify:user:") && uri.endsWith(":collection")) LIKED_URI else uri

    suspend fun collection(context: Context, uri: String, hydrateSaved: Boolean = true): CollectionDetail? {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) return null
        val target = canonical(uri)
        return if (target.startsWith("spotify:collection:")) {
            liked(context, token, target)
        } else {
            playlist(context, token, target, hydrateSaved)
        }
    }

    /**
     * The next page of a list. [hydrateSaved] = false skips the "saved in your
     * library" lookup, a second request per page: the play queue and shuffle
     * only need the song ids, and a long playlist walked page by page sent
     * one of those for every 50 songs.
     */
    suspend fun collectionMore(
        context: Context,
        uri: String,
        offset: Int,
        hydrateSaved: Boolean = true,
    ): TrackPage? {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) return null
        val target = canonical(uri)
        return withContext(Dispatchers.Default) {
            if (target.startsWith("spotify:collection:")) {
                val page = likedPage(context, token, target, offset, PAGE) ?: return@withContext null
                TrackPage(
                    rows = likedRows(page),
                    total = page.optInt("totalCount", 0),
                    offset = offset,
                    fetched = page.optJSONArray("items")?.length() ?: 0,
                )
            } else {
                val playlist = playlistPage(context, token, uri, offset, PAGE) ?: return@withContext null
                val content = playlist.optJSONObject("content")
                TrackPage(
                    rows = RadioStations.inGenerationOrder(
                        context,
                        uri,
                        if (hydrateSaved) withSaved(context, playlistRows(content)) else playlistRows(content),
                    ),
                    total = content?.optInt("totalCount", 0) ?: 0,
                    offset = offset,
                    fetched = content?.optJSONArray("items")?.length() ?: 0,
                )
            }
        }
    }

    private suspend fun liked(context: Context, token: String, uri: String): CollectionDetail? =
        withContext(Dispatchers.Default) {
            val page = likedPage(context, token, uri, 0, PAGE) ?: return@withContext null
            val total = page.optInt("totalCount", 0)
            val rows = likedRows(page)
            log.i("liked $uri -> ${rows.size}/$total")
            CollectionDetail(
                uri = uri,
                title = "Liked Songs",
                creator = "",
                saveCount = if (total == 1) "1 song" else "$total songs",
                description = "",
                imageUrl = LIKED_COVER,
                colorHex = "#5018F0",
                tracks = rows,
                total = total,
                offset = 0,
                fetched = page.optJSONArray("items")?.length() ?: 0,
            )
        }

    private suspend fun likedPage(
        context: Context,
        token: String,
        uri: String,
        offset: Int,
        limit: Int,
    ): JSONObject? {
        val variables = JSONObject()
            .put("uri", uri)
            .put("offset", offset)
            .put("limit", limit)
            .toString()
        val fresh = Pathfinder.queryPost(context, token, OP_LIKED, variables)
        val node = fresh?.optJSONObject("data")?.optJSONObject("me")
            ?.optJSONObject("library")?.optJSONObject("tracks")
        if (node != null && offset == 0) {
            PlaylistPageCache.store(context, uri, node)
            return node
        }
        // The wire would not answer — no network, a refusal — so the page
        // this list last wore opens instead of nothing.
        if (node == null && offset == 0) {
            val cached = PlaylistPageCache.load(context, uri) ?: return null
            log.i("liked $uri served from the page cache")
            return cached
        }
        return node
    }

    private fun likedRows(page: JSONObject): List<TrackRow> {
        val items = page.optJSONArray("items")
        val rows = ArrayList<TrackRow>(items?.length() ?: 0)
        for (i in 0 until (items?.length() ?: 0)) {
            val node = items?.optJSONObject(i)?.optJSONObject("track") ?: continue
            track(node.optJSONObject("data"), node.optString("_uri"), savedHint = true)?.let(rows::add)
        }
        return rows
    }

    private suspend fun playlistPage(
        context: Context,
        token: String,
        uri: String,
        offset: Int,
        limit: Int,
    ): JSONObject? {
        val variables = JSONObject()
            .put("uri", uri)
            .put("offset", offset)
            .put("limit", limit)
            .put("enableWatchFeedEntrypoint", false)
            .put("includeEpisodeContentRatingsV2", true)
            .toString()
        val fresh = Pathfinder.queryPost(context, token, OP_PLAYLIST, variables)
        val node = fresh?.optJSONObject("data")?.optJSONObject("playlistV2")
        if (node != null && offset == 0) {
            PlaylistPageCache.store(context, uri, node)
            return node
        }
        // The wire would not answer — no network, a refusal — so the page
        // this playlist last wore opens instead: the page shows its
        // contents with the rows it cannot play dimmed, until the network
        // comes back.
        if (node == null && offset == 0) {
            val cached = PlaylistPageCache.load(context, uri) ?: return null
            log.i("playlist $uri served from the page cache")
            return cached
        }
        return node
    }

    private fun playlistRows(content: JSONObject?): List<TrackRow> {
        val items = content?.optJSONArray("items")
        val rows = ArrayList<TrackRow>(items?.length() ?: 0)
        for (i in 0 until (items?.length() ?: 0)) {
            val entry = items?.optJSONObject(i) ?: continue
            val node = entry.optJSONObject("itemV2") ?: continue
            val addedAt = entryTimestamp(entry)
            track(node.optJSONObject("data"), "")?.let {
                rows.add(it.copy(uid = entry.optString("uid"), addedAt = addedAt))
            }
        }
        if (items != null && items.length() > 0) {
            log.i("playlist page: ${rows.size} row(s), ${rows.count { it.addedAt > 0L }} with addedAt")
            log.i("addedAt: ${rows.map { it.addedAt }.toSet().size} distinct stamp(s)")
        }
        return rows
    }

    private fun entryTimestamp(entry: JSONObject): Long {
        for (key in ADDED_AT_KEYS) {
            val value = entry.opt(key) ?: continue
            val stamp = parseTimestamp(value)
            if (stamp > 0L) return stamp
        }
        return 0L
    }

    private fun parseTimestamp(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        is JSONObject -> value.optLong("milliseconds", 0L).takeIf { it > 0L }
            ?: parseTimestamp(value.optString("isoString"))
        is String -> value.toLongOrNull() ?: parseIso(value)
        else -> 0L
    }

    // One set of formatters per thread (SimpleDateFormat is not thread-safe)
    // instead of a new one for every row of every page.
    private val isoFormats = object : ThreadLocal<List<java.text.SimpleDateFormat>>() {
        override fun initialValue(): List<java.text.SimpleDateFormat> = ISO_PATTERNS.map { pattern ->
            java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
                isLenient = false
            }
        }
    }

    private fun parseIso(text: String): Long {
        if (text.isBlank()) return 0L
        for (format in isoFormats.get().orEmpty()) {
            val parsed = runSuspendCatching {
                format.parse(text)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return 0L
    }

    private fun members(playlist: JSONObject?): List<PlaylistMember> {
        val items = playlist?.optJSONObject("members")?.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<PlaylistMember>(items.length())
        for (i in 0 until items.length()) {
            val node = items.optJSONObject(i) ?: continue
            val user = node.optJSONObject("user")?.optJSONObject("data") ?: continue
            val uri = user.optString("uri")
            if (!uri.startsWith("spotify:user:")) continue
            out += PlaylistMember(
                userId = uri.substringAfterLast(":"),
                uri = uri,
                name = user.optString("name").ifBlank { user.optString("username") },
                avatarUrl = GraphQl.userAvatar(user),
                isOwner = node.optBoolean("isOwner", false),
                permissionLevel = node.optString("permissionLevel"),
            )
        }
        return out
    }

    private suspend fun playlist(
        context: Context,
        token: String,
        uri: String,
        hydrateSaved: Boolean,
    ): CollectionDetail? =
        withContext(Dispatchers.Default) {
            val playlist = playlistPage(context, token, uri, 0, PAGE) ?: return@withContext null
            val content = playlist.optJSONObject("content")
            val rows = RadioStations.inGenerationOrder(
                context,
                uri,
                if (hydrateSaved) withSaved(context, playlistRows(content)) else playlistRows(content),
            )
            val total = content?.optInt("totalCount", rows.size) ?: rows.size
            val owner = playlist.optJSONObject("ownerV2")?.optJSONObject("data")
            val followers = playlist.optLong("followers", 0L)
            val capabilities = playlist.optJSONObject("currentUserCapabilities")
            val editable = capabilities?.optBoolean("canEditItems", false) == true ||
                capabilities?.optBoolean("canEditMetadata", false) == true
            val administrate = capabilities?.optBoolean("canAdministratePermissions", false) == true
            val isPrivate = playlist.optString("basePermission") == PlaylistMember.PERMISSION_BLOCKED
            val detail = CollectionDetail(
                uri = uri,
                title = playlist.optString("name").plainText(),
                creator = owner?.optString("name").orEmpty(),
                creatorAvatarUrl = GraphQl.userAvatar(owner),
                saveCount = when {
                    followers > 0L -> {
                        val formatted = java.text.NumberFormat.getNumberInstance(java.util.Locale.US).format(followers)
                        if (followers == 1L) "1 save" else "$formatted saves"
                    }
                    total == 1 -> "1 song"
                    total > 0 -> "$total songs"
                    else -> ""
                },
                description = playlist.optString("description").plainText(),
                imageUrl = GraphQl.entityImage(playlist),
                colorHex = GraphQl.visualColor(playlist).ifBlank { GraphQl.entityColor(playlist) },
                tracks = rows,
                total = total,
                offset = 0,
                fetched = content?.optJSONArray("items")?.length() ?: 0,
                editable = editable,
                members = members(playlist),
                isPrivate = isPrivate,
                canAdministratePermissions = administrate,
                madeFor = madeForOf(playlist),
            )
            log.i("playlist $uri '${detail.title}' -> ${rows.size}/$total owner='${detail.creator}' " +
                    "followers=$followers editable=$editable administrate=$administrate " +
                    "private=$isPrivate members=${detail.members.size} " +
                    "saved=${rows.count { it.saved == true }} " +
                    "video=${rows.count { it.video }}"
            )
            detail
        }

    /** The header's "Made for" line: the made-for mixes carry the account
     *  they were mixed for in their attributes — Spotify stamps the username
     *  and a display flag; every other playlist carries nothing and keeps
     *  the plain metadata row. */
    private fun madeForOf(playlist: JSONObject?): String? {
        val attrs = playlist?.optJSONArray("attributes") ?: return null
        var username = ""
        var displayed = false
        for (i in 0 until attrs.length()) {
            val attr = attrs.optJSONObject(i) ?: continue
            when (attr.optString("key")) {
                "madeFor.username" -> username = attr.optString("value")
                "madeFor.displayed" -> displayed = attr.optString("value") == "1"
            }
        }
        return if (displayed && username.isNotBlank()) username else null
    }

    /** The "You might also like" shelf under a public playlist's track
     *  list: the playlistSection query answers with sibling playlists —
     *  mostly Spotify's own mixes — riding the playlist's uri. */
    suspend fun suggestedPlaylists(context: Context, uri: String): List<SuggestedPlaylist> {
        if (!uri.startsWith("spotify:playlist:")) return emptyList()
        val token = EncoreAuth.token(context)
        if (token.isBlank()) return emptyList()
        val variables = JSONObject()
            .put("sectionUri", SECTION_MIGHT_ALSO_LIKE)
            .put("playlistUri", uri)
            .toString()
        val answer = Pathfinder.queryPost(context, token, OP_PLAYLIST_SECTION, variables)
            ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val sections = answer.optJSONObject("data")
                ?.optJSONObject("homeSections")
                ?.optJSONArray("sections") ?: return@withContext emptyList()
            val out = ArrayList<SuggestedPlaylist>()
            for (s in 0 until sections.length()) {
                val items = sections.optJSONObject(s)
                    ?.optJSONObject("sectionItems")
                    ?.optJSONArray("items") ?: continue
                for (i in 0 until items.length()) {
                    val data = items.optJSONObject(i)
                        ?.optJSONObject("content")
                        ?.optJSONObject("data") ?: continue
                    val suggestedUri = data.optString("uri")
                    if (!suggestedUri.startsWith("spotify:playlist:") || suggestedUri == uri) continue
                    val owner = data.optJSONObject("ownerV2")?.optJSONObject("data")
                    out += SuggestedPlaylist(
                        uri = suggestedUri,
                        name = data.optString("name").plainText(),
                        ownerName = owner?.optString("name").orEmpty(),
                        imageUrl = GraphQl.entityImage(data),
                    )
                }
            }
            log.i("suggested for $uri: ${out.size} playlist(s)")
            out
        }
    }
}
