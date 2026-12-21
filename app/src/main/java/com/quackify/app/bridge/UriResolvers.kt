package com.quackify.app.bridge

import com.quackify.backend.connect.cluster.ClusterState
import com.quackify.compose.playlist.TrackItem

class UriSources(
    val cluster: ClusterState?,
    val decorated: Map<String, TrackItem>,
    val queue: List<TrackItem>,
    val queueFromContext: List<TrackItem>,
)

fun artistUriOf(uri: String, sources: UriSources): String {
    if (uri.isBlank()) return ""
    sources.cluster?.let { at ->
        if (at.track.uri == uri && at.track.artistUri.isNotBlank()) return at.track.artistUri
        at.window().firstOrNull { it.uri == uri && it.artistUri.isNotBlank() }?.let { return it.artistUri }
    }
    sources.decorated[uri]?.let { if (it.artistUri.isNotBlank()) return it.artistUri }
    (sources.queue + sources.queueFromContext)
        .firstOrNull { it.uri == uri && it.artistUri.isNotBlank() }
        ?.let { return it.artistUri }
    return ""
}

fun artistUrisOf(uri: String, sources: UriSources): List<String> {
    if (uri.isBlank()) return emptyList()
    sources.decorated[uri]?.let { if (it.artistUris.isNotEmpty()) return it.artistUris }
    (sources.queue + sources.queueFromContext)
        .firstOrNull { it.uri == uri && it.artistUris.isNotEmpty() }
        ?.let { return it.artistUris }
    return emptyList()
}

fun albumUriOf(uri: String, sources: UriSources): String {
    if (uri.isBlank()) return ""
    sources.cluster?.let { at ->
        if (at.track.uri == uri && at.track.albumUri.isNotBlank()) return at.track.albumUri
        at.window().firstOrNull { it.uri == uri && it.albumUri.isNotBlank() }?.let { return it.albumUri }
    }
    sources.decorated[uri]?.let { if (it.albumUri.isNotBlank()) return it.albumUri }
    (sources.queue + sources.queueFromContext)
        .firstOrNull { it.uri == uri && it.albumUri.isNotBlank() }
        ?.let { return it.albumUri }
    return ""
}

fun albumNameOf(uri: String, sources: UriSources): String {
    if (uri.isBlank()) return ""
    sources.cluster?.let { at ->
        if (at.track.uri == uri && at.track.albumTitle.isNotBlank()) return at.track.albumTitle
        at.window().firstOrNull { it.uri == uri && it.albumTitle.isNotBlank() }?.let { return it.albumTitle }
    }
    sources.decorated[uri]?.let { if (it.albumName.isNotBlank()) return it.albumName }
    (sources.queue + sources.queueFromContext)
        .firstOrNull { it.uri == uri && it.albumName.isNotBlank() }
        ?.let { return it.albumName }
    return ""
}
