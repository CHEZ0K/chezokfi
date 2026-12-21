package com.quackify.compose.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncorePlayButton
import com.quackify.compose.components.LocalSheetToastState
import com.quackify.compose.components.QuackifyToastHost
import com.quackify.compose.components.rememberQuackifyToastState
import com.quackify.compose.downloads.LocalPlaylists
import com.quackify.compose.downloads.ThinDownloadBar
import com.quackify.compose.downloads.TrackDownloads
import com.quackify.compose.sheets.DarkSystemBarsSheet
import com.quackify.compose.sheets.DeleteConfirmDialog
import com.quackify.compose.sheets.EncoreCreateNameDialog
import com.quackify.compose.sheets.EncoreModalBottomSheet
import com.quackify.compose.sheets.SortDirection
import com.quackify.compose.shell.ComposePlaybackState
import com.quackify.compose.shell.ComposePlayerListener
import com.quackify.compose.shell.PlaybackProgress
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.rememberBottomPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.text.DateFormat

@Composable
fun LocalFilesScreen(
    onBackClick: () -> Unit,
    playerListener: ComposePlayerListener? = null,
    playbackState: ComposePlaybackState? = null,
    progressState: PlaybackProgress? = null,
) {
    val context = LocalContext.current
    val toast = rememberQuackifyToastState()
    val restoreScope = rememberCoroutineScope()
    val allEntries = TrackDownloads.rememberRegistry(context)
    var searchQuery by remember { mutableStateOf("") }
    var sortOpen by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(LocalFileSortOption.TITLE) }
    var sortDirection by remember { mutableStateOf(SortDirection.ASCENDING) }
    var filterOpen by remember { mutableStateOf(false) }
    var sourceFilter by remember { mutableStateOf(LocalFileSourceFilter.ALL) }
    var typeFilter by remember { mutableStateOf<String?>(null) }
    val bottomPadding = rememberBottomPadding()
    var openEntry by remember { mutableStateOf<TrackDownloads.LocalFileEntry?>(null) }
    var restoreSheetOpen by remember { mutableStateOf(false) }
    var restoreBusy by remember { mutableStateOf(false) }
    var rebuildSheetOpen by remember { mutableStateOf(false) }
    var rebuildBusy by remember { mutableStateOf(false) }
    var missingUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var importBusy by remember { mutableStateOf(false) }
    var checkBusy by remember { mutableStateOf(false) }
    var clearUnusedSheetOpen by remember { mutableStateOf(false) }
    var resetSheetOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TrackDownloads.LocalFileEntry?>(null) }
    var addToPlaylist by remember { mutableStateOf<TrackDownloads.LocalFileEntry?>(null) }
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var playlistOptions by remember { mutableStateOf<LocalPlaylists.Playlist?>(null) }
    var confirmDeletePlaylist by remember { mutableStateOf<LocalPlaylists.Playlist?>(null) }
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }

    LaunchedEffect(Unit) { LocalPlaylists.load(context) }
    val playlists by LocalPlaylists.playlists.collectAsState()
    val localQueuePlaying = playbackState?.contextUri == TrackDownloads.LOCAL_QUEUE_CONTEXT
    val playerNowUri = playbackState?.trackUri.takeIf { localQueuePlaying }
    val playerPlaying = playbackState?.isPlaying == true
    val playFraction = progressState?.progress.takeIf { localQueuePlaying && playerNowUri != null }

    val entries = remember(
        allEntries, selectedPlaylistId, playlists, searchQuery, sortOption, sortDirection,
        sourceFilter, typeFilter
    ) {
        val scoped = if (selectedPlaylistId != null) {
            val order = playlists.firstOrNull { it.id == selectedPlaylistId }?.trackUris.orEmpty()
            val byUri = allEntries.associateBy { it.uri }
            order.mapNotNull { byUri[it] }
        } else {
            allEntries
        }
        val query = searchQuery.trim()
        val filtered = if (query.isEmpty()) scoped else scoped.filter { entry ->
            entry.title.contains(query, ignoreCase = true) ||
                entry.artist.contains(query, ignoreCase = true) ||
                entry.fileName.contains(query, ignoreCase = true)
        }
        val sourced = when (sourceFilter) {
            LocalFileSourceFilter.ALL -> filtered
            LocalFileSourceFilter.DOWNLOADED -> filtered.filter { !it.imported }
            LocalFileSourceFilter.IMPORTED -> filtered.filter { it.imported }
        }
        val typed = if (typeFilter == null) sourced else sourced.filter { entry ->
            localFileExtension(entry.fileName) == typeFilter
        }
        val comparator = when (sortOption) {
            LocalFileSortOption.TITLE -> compareBy<TrackDownloads.LocalFileEntry> { it.title.lowercase() }
                .thenBy { it.fileName.lowercase() }
            LocalFileSortOption.TIME -> compareBy { it.downloadedAt }
            LocalFileSortOption.SIZE -> compareBy { it.bytes }
        }
        if (sortDirection == SortDirection.DESCENDING) {
            typed.sortedWith(comparator.reversed())
        } else {
            typed.sortedWith(comparator)
        }
    }

    val availableFormats = remember(allEntries, playlists, selectedPlaylistId) {
        val inScope = if (selectedPlaylistId != null) {
            val order = playlists.firstOrNull { it.id == selectedPlaylistId }?.trackUris.orEmpty()
            val byUri = allEntries.associateBy { it.uri }
            order.mapNotNull { byUri[it] }
        } else {
            allEntries
        }
        inScope.map { localFileExtension(it.fileName) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }
    val filtersActive = searchQuery.isNotBlank() ||
        sourceFilter != LocalFileSourceFilter.ALL ||
        typeFilter != null

    val flights by TrackDownloads.flights.collectAsState()
    val activeFlight by TrackDownloads.active.collectAsState()
    val flightRows = remember(flights, activeFlight, selectedPlaylistId) {
        if (selectedPlaylistId != null) emptyList()
        else flights.entries.toList().sortedBy { it.key != activeFlight }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty() && !importBusy) {
            importBusy = true
            restoreScope.launch {
                val added = withContext(Dispatchers.IO) { TrackDownloads.importUris(context, uris) }
                importBusy = false
                toast.show(
                    if (added > 0) {
                        context.getString(R.string.local_files_imported_count, added)
                    } else {
                        context.getString(R.string.local_files_import_none)
                    }
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .animatedStatusBarsPadding(),
            contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)
        ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_arrow_left_24,
                    contentDescription = stringResource(R.string.back),
                    onClick = onBackClick,
                    tint = EncoreColors.TextPrimary
                )
                Spacer(modifier = Modifier.weight(1f))
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_plus_24,
                    contentDescription = stringResource(R.string.import_from_device),
                    onClick = { if (!importBusy) importPicker.launch(arrayOf("audio/*")) },
                    tint = EncoreColors.TextPrimary
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.local_files),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Text(
                text = stringResource(
                    R.string.local_files_header_count,
                    entries.size,
                    formatCacheSize(entries.sumOf { it.bytes }),
                ),
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (allEntries.isEmpty()) {
                                toast.show(context.getString(R.string.local_files_empty))
                                return@clickable
                            }
                            if (checkBusy) return@clickable
                            checkBusy = true
                            restoreScope.launch {
                                val missing = withContext(Dispatchers.IO) {
                                    TrackDownloads.missingEntries(context)
                                }
                                missingUris = missing.map { it.uri }.toSet()
                                checkBusy = false
                                toast.show(
                                    if (missing.isNotEmpty()) {
                                        context.getString(R.string.local_files_missing_count, missing.size)
                                    } else {
                                        context.getString(R.string.local_files_all_present)
                                    }
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_downloaded_24),
                        contentDescription = stringResource(R.string.check_local_files),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { if (!restoreBusy) restoreSheetOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_reload_24),
                        contentDescription = stringResource(R.string.local_files_restore),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { if (!rebuildBusy) rebuildSheetOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_search_audio_24),
                        contentDescription = stringResource(R.string.local_files_rebuild),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { clearUnusedSheetOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_delete_24),
                        contentDescription = stringResource(R.string.clear_unused_local_files),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { resetSheetOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_trash_24),
                        contentDescription = stringResource(R.string.reset_local_files),
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (entries.isEmpty()) return@clickable
                            val played = playerListener?.onPlayLocalQueue(entries.shuffled(), 0) ?: false
                            if (!played) {
                                toast.show(context.getString(R.string.local_file_play_failed))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_shuffle_24),
                        contentDescription = stringResource(R.string.shuffle),
                        tint = EncoreColors.TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                EncorePlayButton(
                    isPlaying = localQueuePlaying && playerPlaying,
                    enabled = entries.isNotEmpty(),
                    onClick = {
                        if (localQueuePlaying && playerPlaying) {
                            playerListener?.onPlayPause()
                        } else {
                            val played = playerListener?.onPlayLocalQueue(entries, 0) ?: false
                            if (!played) {
                                toast.show(context.getString(R.string.local_file_play_failed))
                            }
                        }
                    },
                    size = 56.dp,
                    iconSize = 26.dp
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlaylistPill(
                    label = stringResource(R.string.all_files),
                    selected = selectedPlaylistId == null,
                    onClick = { selectedPlaylistId = null }
                )
                playlists.forEach { playlist ->
                    PlaylistPill(
                        label = playlist.name,
                        selected = selectedPlaylistId == playlist.id,
                        onClick = { selectedPlaylistId = playlist.id },
                        onLongClick = { playlistOptions = playlist }
                    )
                }
                PlaylistPill(
                    label = stringResource(R.string.new_local_playlist),
                    selected = false,
                    leadingPlus = true,
                    onClick = {
                        nameRequest = NameRequest(
                            title = context.getString(R.string.give_your_playlist_a_name),
                            initial = "",
                            onConfirm = { name -> LocalPlaylists.create(context, name) }
                        )
                    }
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.12f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.08f),
                            CircleShape
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_search_24),
                        contentDescription = null,
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search),
                                style = EncoreTheme.typography.bodySmall.copy(
                                    color = EncoreColors.TextSecondary
                                )
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = EncoreTheme.typography.bodySmall.copy(
                                color = EncoreColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(EncoreColors.Green),
                            singleLine = true
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            painter = painterResource(R.drawable.encore_icon_x_24),
                            contentDescription = stringResource(R.string.clear_search),
                            tint = EncoreColors.TextSecondary,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { searchQuery = "" }
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_sort_24,
                    contentDescription = stringResource(R.string.sort),
                    onClick = { sortOpen = true },
                    tint = EncoreColors.TextPrimary
                )
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_filter_24,
                    contentDescription = stringResource(R.string.filter),
                    onClick = { filterOpen = true },
                    tint = if (sourceFilter != LocalFileSourceFilter.ALL || typeFilter != null) {
                        EncoreColors.Green
                    } else {
                        EncoreColors.TextPrimary
                    }
                )
            }
        }

            if (entries.isEmpty() && flightRows.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(
                            if (filtersActive) {
                                R.drawable.encore_icon_search_24
                            } else if (selectedPlaylistId == null) {
                                R.drawable.encore_icon_downloaded_24
                            } else {
                                R.drawable.encore_icon_playlist_24
                            }
                        ),
                        contentDescription = null,
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = stringResource(
                            when {
                                filtersActive && searchQuery.isNotBlank() -> R.string.local_files_no_results
                                filtersActive -> R.string.local_files_no_matches
                                selectedPlaylistId == null -> R.string.local_files_empty
                                else -> R.string.local_playlist_empty
                            },
                            if (searchQuery.isNotBlank()) searchQuery.trim() else ""
                        ),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary
                        )
                    )
                }
            }
            } else {
                items(flightRows, key = { (uri, _) -> "flight:$uri" }) { (uri, progress) ->
                    LocalFlightRow(
                        progress = progress,
                        active = uri == activeFlight,
                        onCancel = { TrackDownloads.cancel(uri) }
                    )
                }
                itemsIndexed(entries, key = { _, entry -> entry.uri }) { index, entry ->
                    val entryMissing = entry.uri in missingUris
                    LocalFileRow(
                        entry = entry,
                        isNow = playerNowUri == entry.uri,
                        isPlaying = playerNowUri == entry.uri && playerPlaying,
                        playFraction = if (playerNowUri == entry.uri) playFraction else null,
                        missing = entryMissing,
                        onRowClick = {
                            if (entryMissing) {
                                toast.show(context.getString(R.string.local_file_play_failed))
                            } else if (playerNowUri == entry.uri) {
                                playerListener?.onPlayPause()
                            } else {
                                val played = playerListener?.onPlayLocalQueue(entries, index) ?: false
                                if (!played) {
                                    toast.show(context.getString(R.string.local_file_play_failed))
                                }
                            }
                        },
                        onMoreClick = { openEntry = entry }
                    )
                }
            }
        }

        if (toast.entries.isNotEmpty()) {
            QuackifyToastHost(
                state = toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = bottomPadding + 24.dp)
            )
        }
    }

    // This screen keeps its own toast voice, so its sheets read that one
    // for the popup that shows a toast above them instead of behind their
    // own window.
    CompositionLocalProvider(LocalSheetToastState provides toast) {
    LocalFilesSortSheet(
        isOpen = sortOpen,
        currentSort = sortOption,
        currentDirection = sortDirection,
        onSortSelected = { option, direction ->
            sortOption = option
            sortDirection = direction
        },
        onDismiss = { sortOpen = false }
    )

    LocalFilesFilterSheet(
        isOpen = filterOpen,
        currentSource = sourceFilter,
        currentType = typeFilter,
        availableFormats = availableFormats,
        onSourceSelected = { sourceFilter = it },
        onTypeSelected = { typeFilter = it },
        onDismiss = { filterOpen = false }
    )

    openEntry?.let { entry ->
        LocalFileInfoSheet(
            entry = entry,
            onDismiss = { openEntry = null },
            onAddToPlaylist = {
                openEntry = null
                addToPlaylist = entry
            },
            onDelete = {
                openEntry = null
                confirmDelete = entry
            },
            missing = entry.uri in missingUris
        )
    }

    addToPlaylist?.let { entry ->
        LocalPlaylistPickerSheet(
            entry = entry,
            playlists = playlists,
            onDismiss = { addToPlaylist = null },
            onToggle = { playlistId ->
                val contains = LocalPlaylists.toggleTrack(context, playlistId, entry.uri)
                toast.show(
                    context.getString(
                        if (contains) {
                            R.string.added_to_local_playlist
                        } else {
                            R.string.removed_from_local_playlist
                        }
                    )
                )
            },
            onCreateNew = {
                nameRequest = NameRequest(
                    title = context.getString(R.string.give_your_playlist_a_name),
                    initial = "",
                    onConfirm = { name ->
                        LocalPlaylists.create(context, name)?.let { playlist ->
                            LocalPlaylists.toggleTrack(context, playlist.id, entry.uri)
                        }
                    }
                )
            }
        )
    }

    playlistOptions?.let { playlist ->
        LocalPlaylistOptionsSheet(
            playlist = playlist,
            onDismiss = { playlistOptions = null },
            onRename = {
                playlistOptions = null
                nameRequest = NameRequest(
                    title = context.getString(R.string.rename_local_playlist),
                    initial = playlist.name,
                    onConfirm = { name -> LocalPlaylists.rename(context, playlist.id, name) }
                )
            },
            onDelete = {
                playlistOptions = null
                confirmDeletePlaylist = playlist
            }
        )
    }

    confirmDeletePlaylist?.let { playlist ->
        DeleteConfirmDialog(
            title = stringResource(R.string.delete_playlist_title),
            message = stringResource(R.string.delete_local_playlist_message, playlist.name),
            onConfirm = {
                confirmDeletePlaylist = null
                LocalPlaylists.delete(context, playlist.id)
                if (selectedPlaylistId == playlist.id) selectedPlaylistId = null
            },
            onDismiss = { confirmDeletePlaylist = null }
        )
    }

    nameRequest?.let { request ->
        EncoreCreateNameDialog(
            isOpen = true,
            title = request.title,
            initialName = request.initial,
            onConfirm = { name ->
                nameRequest = null
                request.onConfirm(name)
            },
            onDismiss = {
                nameRequest = null
                request.onDismiss()
            }
        )
    }

    confirmDelete?.let { entry ->
        DeleteConfirmDialog(
            title = stringResource(
                if (entry.imported) R.string.remove_from_local_files_title else R.string.delete_local_file_title
            ),
            message = stringResource(
                if (entry.imported) R.string.remove_from_local_files_message else R.string.delete_local_file_message,
                entry.title
            ),
            onConfirm = {
                confirmDelete = null
                val ok = TrackDownloads.delete(context, entry)
                toast.show(
                    context.getString(
                        if (ok) R.string.local_file_deleted else R.string.local_file_delete_failed
                    )
                )
            },
            onDismiss = { confirmDelete = null }
        )
    }

    if (restoreSheetOpen) {
        // Scoped storage hides MediaStore rows another install contributed
        // and keeps the public Downloads folder closed to the file API
        // until the app holds read access to audio — so the restore asks
        // for it before it walks. Without the grant every scan honestly
        // answers zero; the "No local files found to restore" right after
        // a reinstall was this, not a folder that went missing.
        val restoreReadPermission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            @Suppress("DEPRECATION")
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val runRestore: (Boolean) -> Unit = { granted ->
            restoreBusy = true
            restoreScope.launch {
                val restored = if (granted) TrackDownloads.restoreFromDisk(context) else 0
                restoreBusy = false
                restoreSheetOpen = false
                toast.show(
                    if (!granted) {
                        context.getString(R.string.local_files_restore_permission)
                    } else if (restored > 0) {
                        context.getString(R.string.local_files_restored_count, restored)
                    } else {
                        context.getString(R.string.local_files_restore_none)
                    }
                )
            }
        }
        val restorePermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted -> runRestore(granted) }
        LocalRestoreSheet(
            busy = restoreBusy,
            titleRes = R.string.local_files_restore,
            descRes = R.string.local_files_restore_desc,
            confirmRes = R.string.local_files_restore_confirm,
            busyRes = R.string.local_files_restoring,
            onDismiss = { if (!restoreBusy) restoreSheetOpen = false },
            onRestore = {
                if (restoreBusy) return@LocalRestoreSheet
                if (ContextCompat.checkSelfPermission(context, restoreReadPermission) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runRestore(true)
                } else {
                    restorePermission.launch(restoreReadPermission)
                }
            }
        )
    }

    if (rebuildSheetOpen) {
        // The rebuild re-reads the folder exactly the way the restore does,
        // so it rides the same read grant — and the same fallback to the
        // folder walk once the grant stands.
        val rebuildReadPermission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            @Suppress("DEPRECATION")
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val runRebuild: (Boolean) -> Unit = { granted ->
            rebuildBusy = true
            restoreScope.launch {
                val rebuilt = if (granted) TrackDownloads.rebuildIndex(context) else 0
                rebuildBusy = false
                rebuildSheetOpen = false
                // The re-read list is fresh off the disk: nothing in it can
                // be missing yet, so the last check's findings retire.
                missingUris = emptySet()
                toast.show(
                    if (!granted) {
                        context.getString(R.string.local_files_restore_permission)
                    } else if (rebuilt > 0) {
                        context.getString(R.string.local_files_rebuilt_count, rebuilt)
                    } else {
                        context.getString(R.string.local_files_rebuild_none)
                    }
                )
            }
        }
        val rebuildPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted -> runRebuild(granted) }
        LocalRestoreSheet(
            busy = rebuildBusy,
            titleRes = R.string.local_files_rebuild,
            descRes = R.string.local_files_rebuild_desc,
            confirmRes = R.string.local_files_rebuild_confirm,
            busyRes = R.string.local_files_rebuilding,
            onDismiss = { if (!rebuildBusy) rebuildSheetOpen = false },
            onRestore = {
                if (rebuildBusy) return@LocalRestoreSheet
                if (ContextCompat.checkSelfPermission(context, rebuildReadPermission) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    runRebuild(true)
                } else {
                    rebuildPermission.launch(rebuildReadPermission)
                }
            }
        )
    }

    if (clearUnusedSheetOpen) {
        DeleteConfirmDialog(
            title = stringResource(R.string.clear_unused_local_files),
            message = stringResource(R.string.clear_unused_local_files_message),
            confirmLabel = stringResource(R.string.clear_unused_local_files),
            onConfirm = {
                clearUnusedSheetOpen = false
                restoreScope.launch {
                    val swept = TrackDownloads.clearUnused(context)
                    toast.show(context.getString(R.string.unused_files_cleared, swept))
                }
            },
            onDismiss = { clearUnusedSheetOpen = false }
        )
    }

    if (resetSheetOpen) {
        DeleteConfirmDialog(
            title = stringResource(R.string.reset_local_files),
            message = stringResource(R.string.reset_local_files_message),
            confirmLabel = stringResource(R.string.reset_local_files),
            onConfirm = {
                resetSheetOpen = false
                selectedPlaylistId = null
                restoreScope.launch {
                    TrackDownloads.reset(context)
                    toast.show(context.getString(R.string.local_files_reset))
                }
            },
            onDismiss = { resetSheetOpen = false }
        )
    }
    }
}

private class NameRequest(
    val title: String,
    val initial: String,
    val onConfirm: (String) -> Unit,
    val onDismiss: () -> Unit = {},
)

private enum class LocalFileSortOption(
    val displayNameRes: Int,
    val defaultDirection: SortDirection
) {
    TITLE(R.string.title, SortDirection.ASCENDING),
    TIME(R.string.time, SortDirection.DESCENDING),
    SIZE(R.string.file_size, SortDirection.DESCENDING);
}

private enum class LocalFileSourceFilter(val displayNameRes: Int) {
    ALL(R.string.all),
    DOWNLOADED(R.string.downloaded),
    IMPORTED(R.string.file_source_imported);
}

private fun localFileExtension(fileName: String): String =
    fileName.substringAfterLast('.', "").lowercase()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalFilesSortSheet(
    isOpen: Boolean,
    currentSort: LocalFileSortOption,
    currentDirection: SortDirection,
    onSortSelected: (LocalFileSortOption, SortDirection) -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x4DFFFFFF))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
        ) {
            Text(
                text = stringResource(R.string.sort_by),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x1AFFFFFF))
            )
            Spacer(modifier = Modifier.height(8.dp))

            LocalFileSortOption.values().forEach { option ->
                val isSelected = option == currentSort
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable {
                            val newDirection = if (isSelected) {
                                currentDirection.toggle()
                            } else {
                                option.defaultDirection
                            }
                            onSortSelected(option, newDirection)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(option.displayNameRes),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) EncoreColors.Green else EncoreColors.TextPrimary,
                            fontSize = 15.sp
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    if (isSelected) {
                        Icon(
                            painter = painterResource(
                                id = if (currentDirection == SortDirection.ASCENDING) {
                                    R.drawable.encore_icon_arrow_up_24
                                } else {
                                    R.drawable.encore_icon_arrow_down_24
                                }
                            ),
                            contentDescription = stringResource(
                                if (currentDirection == SortDirection.ASCENDING) {
                                    R.string.sorted_ascending
                                } else {
                                    R.string.sorted_descending
                                }
                            ),
                            tint = EncoreColors.Green,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalFilesFilterSheet(
    isOpen: Boolean,
    currentSource: LocalFileSourceFilter,
    currentType: String?,
    availableFormats: List<String>,
    onSourceSelected: (LocalFileSourceFilter) -> Unit,
    onTypeSelected: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x4DFFFFFF))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
        ) {
            Text(
                text = stringResource(R.string.filter),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x1AFFFFFF))
            )
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.local_files_filter_source),
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
            LocalFileSourceFilter.values().forEach { source ->
                LocalFilesFilterRow(
                    label = stringResource(source.displayNameRes),
                    selected = source == currentSource,
                    onClick = { onSourceSelected(source) }
                )
            }

            if (availableFormats.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.local_files_filter_file_type),
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
                LocalFilesFilterRow(
                    label = stringResource(R.string.local_files_all_formats),
                    selected = currentType == null,
                    onClick = { onTypeSelected(null) }
                )
                availableFormats.forEach { format ->
                    LocalFilesFilterRow(
                        label = format.uppercase(),
                        selected = currentType == format,
                        onClick = { onTypeSelected(format) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LocalFilesFilterRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) EncoreColors.Green else EncoreColors.TextPrimary,
                fontSize = 15.sp
            ),
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.encore_icon_check_24),
                contentDescription = null,
                tint = EncoreColors.Green,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    leadingPlus: Boolean = false
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) {
                    EncoreColors.Green.copy(alpha = 0.18f)
                } else {
                    EncoreColors.TextSecondary.copy(alpha = 0.12f)
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingPlus) {
            Icon(
                painter = painterResource(R.drawable.encore_icon_plus_24),
                contentDescription = null,
                tint = EncoreColors.Green,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                color = if (selected) EncoreColors.Green else EncoreColors.TextPrimary
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LocalFileRow(
    entry: TrackDownloads.LocalFileEntry,
    isNow: Boolean,
    isPlaying: Boolean,
    playFraction: Float?,
    onRowClick: () -> Unit,
    onMoreClick: () -> Unit,
    missing: Boolean = false
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clickable(onClick = onRowClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(EncoreColors.TextSecondary.copy(alpha = 0.2f))
                    .graphicsLayer { alpha = if (missing) 0.4f else 1f },
                contentAlignment = Alignment.Center
            ) {
                EncoreArtworkImage(
                    imageUrl = entry.imageUrl,
                    contentDescription = entry.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 4.dp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = entry.title,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isNow -> EncoreColors.Green
                            missing -> EncoreColors.TextPrimary.copy(alpha = 0.45f)
                            else -> EncoreColors.TextPrimary
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (missing) {
                        entry.artist.ifBlank { stringResource(R.string.imported_file) } +
                            " • " + stringResource(R.string.local_file_missing)
                    } else {
                        entry.artist.ifBlank { stringResource(R.string.imported_file) }
                    },
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = if (missing) {
                            EncoreColors.TextSecondary.copy(alpha = 0.6f)
                        } else {
                            EncoreColors.TextSecondary
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isNow) {
                Icon(
                    painter = painterResource(
                        if (isPlaying) {
                            R.drawable.encore_icon_pause_24
                        } else {
                            R.drawable.encore_icon_play_24
                        }
                    ),
                    contentDescription = stringResource(
                        if (isPlaying) R.string.pause else R.string.play
                    ),
                    tint = EncoreColors.Green,
                    modifier = Modifier.size(20.dp)
                )
            } else if (missing) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_x_24),
                    contentDescription = stringResource(R.string.local_file_missing),
                    tint = EncoreColors.Error.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    painter = painterResource(
                        if (entry.imported) {
                            R.drawable.encore_icon_device_mobile_24
                        } else {
                            R.drawable.encore_icon_downloaded_24
                        }
                    ),
                    contentDescription = stringResource(
                        if (entry.imported) R.string.file_source_imported else R.string.downloaded
                    ),
                    tint = if (entry.imported) EncoreColors.TextSecondary else EncoreColors.Green,
                    modifier = Modifier.size(20.dp)
                )
            }
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_more_android_24,
                contentDescription = stringResource(R.string.more_options_for, entry.title),
                onClick = onMoreClick,
                size = 36.dp,
                iconSize = 20.dp
            )
        }
        if (isNow && playFraction != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .align(Alignment.BottomCenter),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(2.dp)
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(playFraction)
                            .fillMaxHeight()
                            .background(EncoreColors.Green)
                    )
                }
            }
        } else {
            ThinDownloadBar(
                uri = entry.uri,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun LocalFlightRow(
    progress: TrackDownloads.LiveProgress,
    active: Boolean,
    onCancel: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(EncoreColors.TextSecondary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                if (progress.imageUrl != null) {
                    EncoreArtworkImage(
                        imageUrl = progress.imageUrl,
                        contentDescription = progress.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 4.dp
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_track_24),
                        contentDescription = null,
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = progress.title,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = EncoreColors.TextPrimary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        !active -> stringResource(R.string.download_queued)
                        progress.total > 0 -> stringResource(
                            R.string.downloading_percent,
                            (progress.fraction * 100).roundToInt().coerceIn(0, 100)
                        )
                        else -> stringResource(R.string.downloading)
                    },
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = if (active) EncoreColors.Green else EncoreColors.TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_x_24,
                contentDescription = stringResource(R.string.cancel_download),
                onClick = onCancel,
                size = 36.dp,
                iconSize = 20.dp,
                tint = EncoreColors.TextSecondary
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .align(Alignment.BottomCenter),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(2.dp)
                    .background(EncoreColors.TextSecondary.copy(alpha = 0.25f))
            ) {
                if (active) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (progress.total > 0) progress.fraction else 0.04f)
                            .fillMaxHeight()
                            .background(EncoreColors.Green)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalFileInfoSheet(
    entry: TrackDownloads.LocalFileEntry,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit,
    missing: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    // The row's own missing flag rides the last check run; the sheet owes the
    // reader the truth as of the moment it opened, so it asks the entry
    // itself once — a slow check's answer can only be older than the tap.
    var missingNow by remember(entry.uri) { mutableStateOf(missing) }
    LaunchedEffect(entry.uri, entry.filePath, entry.contentUri) {
        missingNow = withContext(Dispatchers.IO) { !TrackDownloads.entryOpens(context, entry) }
    }
    val landedAt = remember(entry.downloadedAt) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(entry.downloadedAt)
    }
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    EncoreArtworkImage(
                        imageUrl = entry.imageUrl,
                        contentDescription = entry.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 4.dp
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = entry.title,
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = if (missingNow) {
                                EncoreColors.TextPrimary.copy(alpha = 0.45f)
                            } else {
                                EncoreColors.TextPrimary
                            }
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (missingNow) {
                            entry.artist.ifBlank { stringResource(R.string.imported_file) } +
                                " • " + stringResource(R.string.local_file_missing)
                        } else {
                            entry.artist.ifBlank { stringResource(R.string.imported_file) }
                        },
                        style = EncoreTheme.typography.bodySmall.copy(
                            color = EncoreColors.TextSecondary
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (missingNow) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(EncoreColors.Error.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_x_24),
                        contentDescription = null,
                        tint = EncoreColors.Error,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.local_file_missing),
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = EncoreColors.Error
                            )
                        )
                        Text(
                            text = stringResource(R.string.local_file_missing_desc),
                            style = EncoreTheme.typography.bodySmall.copy(
                                color = EncoreColors.TextSecondary
                            ),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            LocalFileDetailRow(
                label = stringResource(R.string.file_name),
                value = entry.fileName
            )
            LocalFileDetailRow(
                label = stringResource(R.string.file_source),
                value = stringResource(
                    if (entry.imported) R.string.file_source_imported else R.string.downloaded
                )
            )
            LocalFileDetailRow(
                label = stringResource(R.string.file_location),
                value = if (entry.imported) {
                    stringResource(R.string.imported_from_device)
                } else {
                    entry.filePath.substringBeforeLast('/')
                }
            )
            LocalFileDetailRow(
                label = stringResource(R.string.file_format),
                value = entry.fileName.substringAfterLast('.', "")
                    .uppercase()
            )
            if (entry.bytes > 0) {
                LocalFileDetailRow(
                    label = stringResource(R.string.file_size),
                    value = formatCacheSize(entry.bytes)
                )
            }
            LocalFileDetailRow(
                label = stringResource(
                    if (entry.imported) R.string.file_source_imported else R.string.downloaded
                ),
                value = landedAt
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAddToPlaylist)
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_add_to_playlist_24),
                    contentDescription = null,
                    tint = EncoreColors.TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.add_to_local_playlist),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = EncoreColors.TextPrimary
                    )
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDelete)
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_trash_24),
                    contentDescription = null,
                    tint = EncoreColors.Error,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(
                        if (entry.imported) {
                            R.string.remove_from_local_files
                        } else {
                            R.string.delete_local_file
                        }
                    ),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = EncoreColors.Error
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalPlaylistPickerSheet(
    entry: TrackDownloads.LocalFileEntry,
    playlists: List<LocalPlaylists.Playlist>,
    onDismiss: () -> Unit,
    onToggle: (String) -> Unit,
    onCreateNew: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.add_to_local_playlist),
                style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 12.dp)
            )
            Text(
                text = entry.title,
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            if (playlists.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_local_playlists_yet),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = EncoreColors.TextSecondary
                    ),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            playlists.forEach { playlist ->
                val contains = LocalPlaylists.contains(playlist.id, entry.uri)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggle(playlist.id) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.encore_icon_playlist_24),
                        contentDescription = null,
                        tint = EncoreColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                                color = EncoreColors.TextPrimary
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.local_playlist_track_count, playlist.trackUris.size),
                            style = EncoreTheme.typography.bodySmall.copy(
                                color = EncoreColors.TextSecondary
                            )
                        )
                    }
                    if (contains) {
                        Icon(
                            painter = painterResource(R.drawable.encore_icon_check_24),
                            contentDescription = stringResource(R.string.added_to_local_playlist),
                            tint = EncoreColors.Green,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCreateNew)
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_plus_24),
                    contentDescription = null,
                    tint = EncoreColors.Green,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.new_local_playlist),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        color = EncoreColors.Green
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalPlaylistOptionsSheet(
    playlist: LocalPlaylists.Playlist,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = playlist.name,
                style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.local_playlist_track_count, playlist.trackUris.size),
                style = EncoreTheme.typography.bodySmall.copy(
                    color = EncoreColors.TextSecondary
                ),
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRename)
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_edit_24),
                    contentDescription = null,
                    tint = EncoreColors.TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.rename_local_playlist),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = EncoreColors.TextPrimary
                    )
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDelete)
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.encore_icon_trash_24),
                    contentDescription = null,
                    tint = EncoreColors.Error,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.delete_local_playlist),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = EncoreColors.Error
                    )
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalRestoreSheet(
    busy: Boolean,
    titleRes: Int,
    descRes: Int,
    confirmRes: Int,
    busyRes: Int,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animatedNavigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(titleRes),
                style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = stringResource(descRes),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(EncoreColors.TextSecondary.copy(alpha = 0.14f))
                        .clickable(enabled = !busy, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(EncoreColors.Green.copy(alpha = if (busy) 0.4f else 1f))
                        .clickable(enabled = !busy, onClick = onRestore),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(
                            if (busy) busyRes else confirmRes
                        ),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            fontSize = 14.sp
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/** One line of the file's record: a quiet label over the value it names. */
@Composable
private fun LocalFileDetailRow(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodySmall.copy(
                color = EncoreColors.TextSecondary
            )
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = EncoreTheme.typography.bodyMedium.copy(
                color = EncoreColors.TextPrimary
            )
        )
    }
}
