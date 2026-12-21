package com.quackify.compose.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.model.RecentAction
import com.quackify.backend.model.RecentItem
import com.quackify.backend.model.RecentItemKind
import com.quackify.compose.R
import com.quackify.compose.components.EncoreChip
import com.quackify.compose.components.EncoreExplicitTag
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncoreTrackRow
import com.quackify.compose.components.matchesCurrent
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.TrackListSkeleton
import com.quackify.compose.format.formatCount
import com.quackify.compose.format.formatTrackLength
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.rememberBottomPadding
import com.quackify.compose.theme.encoreCardSurface
import com.quackify.compose.sheets.DarkSystemBarsSheet
import com.quackify.compose.sheets.EncoreModalBottomSheet
import com.quackify.compose.util.rememberIsOffline
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * artist that follow each other collapse into one expandable artist group,
 */
data class HistoryStats(
    val totalPlayedMs: Long = 0L,
    val listenStreakDays: Int = 0,
    val loginStreakDays: Int = 0,
    val topArtistName: String = "",
    val topArtistUri: String = "",
    val topArtistPlays: Int = 0,
    val topArtistImageUrl: String? = null,
    val topPlaylistName: String = "",
    val topPlaylistUri: String = "",
    val topPlaylistPlays: Int = 0,
    val topPlaylistImageUrl: String? = null,
    val topReplayTitle: String = "",
    val topReplayArtist: String = "",
    val topReplayPlays: Int = 0,
    val topReplayImageUrl: String? = null,
    val daysMs: Map<String, Long> = emptyMap(),
    val loginDays: Set<String> = emptySet(),
    val topArtists: List<HistoryStatTally> = emptyList(),
    val topPlaylists: List<HistoryStatTally> = emptyList(),
    val topReplays: List<HistoryReplay> = emptyList(),
) {
    val hasAny: Boolean
        get() = totalPlayedMs > 0L || listenStreakDays > 0 || loginStreakDays > 0 ||
            topArtistName.isNotBlank() || topPlaylistName.isNotBlank() || topReplayTitle.isNotBlank()
}

data class HistoryStatTally(
    val uri: String = "",
    val name: String = "",
    val plays: Int = 0,
)

data class HistoryReplay(
    val title: String = "",
    val artist: String = "",
    val plays: Int = 0,
    val imageUrl: String? = null,
)

enum class HistoryStatKind {
    MINUTES_PLAYED,
    LISTENING_STREAK,
    LOGIN_STREAK,
    TOP_ARTIST,
    TOP_PLAYLIST,
    MOST_REPLAYED,
}

@Composable
fun HistoryScreen(
    onBackClick: () -> Unit,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit = {},
    onTrackAddToQueue: (TrackItem) -> Unit = {},
    currentTrackTitle: String = "",
    currentTrackUri: String = "",
    isPlaying: Boolean = false,
    todayTracks: List<TrackItem> = emptyList(),
    yesterdayTracks: List<TrackItem> = emptyList(),
    earlierTracks: List<TrackItem> = emptyList(),
    stats: HistoryStats? = null,
    loading: Boolean = false,
    onClearHistory: (() -> Unit)? = null,
    recentlyPlayed: List<RecentItem> = emptyList(),
    recentlyPlayedLoading: Boolean = false,
    recentlyPlayedFailed: Boolean = false,
    onLoadRecentlyPlayed: (() -> Unit)? = null,
    onRecentlyPlayedSelect: (RecentItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val bottomPadding = rememberBottomPadding()
    var showClearDialog by remember { mutableStateOf(false) }
    var openStat by remember { mutableStateOf<HistoryStatKind?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val hasContent = todayTracks.isNotEmpty() ||
        yesterdayTracks.isNotEmpty() ||
        earlierTracks.isNotEmpty()

    LaunchedEffect(selectedTab) {
        if (selectedTab == 1 && recentlyPlayed.isEmpty() && !recentlyPlayedLoading) {
            onLoadRecentlyPlayed?.invoke()
        }
    }

    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }
    val sectionExpanded = remember { mutableStateMapOf<String, Boolean>() }
    val todayEntries = remember(todayTracks) { groupByArtist(todayTracks) }
    val yesterdayEntries = remember(yesterdayTracks) { groupByArtist(yesterdayTracks) }
    val earlierEntries = remember(earlierTracks) { groupByArtist(earlierTracks) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
            .animatedStatusBarsPadding()
    ) {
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
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.listening_history),
                style = EncoreTheme.typography.titleLarge.copy(fontSize = 20.sp)
            )
            if (selectedTab == 0 && onClearHistory != null && hasContent) {
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.clear_listening_history),
                    style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.Error),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showClearDialog = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EncoreChip(
                text = stringResource(R.string.local_history),
                isSelected = selectedTab == 0,
                onClick = { selectedTab = 0 }
            )
            EncoreChip(
                text = stringResource(R.string.recently_played),
                isSelected = selectedTab == 1,
                onClick = { selectedTab = 1 }
            )
        }

        if (selectedTab == 1) {
            RecentlyPlayedSection(
                items = recentlyPlayed,
                loading = recentlyPlayedLoading,
                failed = recentlyPlayedFailed,
                onRetry = { onLoadRecentlyPlayed?.invoke() },
                onSelect = onRecentlyPlayedSelect,
                bottomPadding = bottomPadding
            )
        } else if (loading && !hasContent) {
            TrackListSkeleton(
                rows = 9,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 8.dp)
            )
        } else if (!hasContent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp)
                    .padding(bottom = bottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.tracks_you_play_will_show_up_here),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = EncoreColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                )
            }
        } else {
            val todayLabel = stringResource(R.string.today)
            val yesterdayLabel = stringResource(R.string.yesterday)
            val earlierLabel = stringResource(R.string.earlier)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding
                )
            ) {
                if (stats != null && stats.hasAny) {
                    item(key = "stats") {
                        HistoryStatsSection(
                            stats = stats,
                            onStatClick = { openStat = it }
                        )
                    }
                }
                historySection(
                    label = todayLabel,
                    entries = todayEntries,
                    currentTrackTitle = currentTrackTitle,
                    currentTrackUri = currentTrackUri,
                    isPlaying = isPlaying,
                    onTrackSelect = onTrackSelect,
                    onTrackOptionsClick = onTrackOptionsClick,
                    onTrackAddToQueue = onTrackAddToQueue,
                    expandedGroups = expandedGroups,
                    isExpanded = sectionExpanded[todayLabel] != false,
                    onToggle = {
                        val wasExpanded = sectionExpanded[todayLabel] != false
                        sectionExpanded[todayLabel] = !wasExpanded
                    }
                )
                historySection(
                    label = yesterdayLabel,
                    entries = yesterdayEntries,
                    currentTrackTitle = currentTrackTitle,
                    currentTrackUri = currentTrackUri,
                    isPlaying = isPlaying,
                    onTrackSelect = onTrackSelect,
                    onTrackOptionsClick = onTrackOptionsClick,
                    onTrackAddToQueue = onTrackAddToQueue,
                    expandedGroups = expandedGroups,
                    isExpanded = sectionExpanded[yesterdayLabel] != false,
                    onToggle = {
                        val wasExpanded = sectionExpanded[yesterdayLabel] != false
                        sectionExpanded[yesterdayLabel] = !wasExpanded
                    }
                )
                historySection(
                    label = earlierLabel,
                    entries = earlierEntries,
                    currentTrackTitle = currentTrackTitle,
                    currentTrackUri = currentTrackUri,
                    isPlaying = isPlaying,
                    onTrackSelect = onTrackSelect,
                    onTrackOptionsClick = onTrackOptionsClick,
                    onTrackAddToQueue = onTrackAddToQueue,
                    expandedGroups = expandedGroups,
                    isExpanded = sectionExpanded[earlierLabel] != false,
                    onToggle = {
                        val wasExpanded = sectionExpanded[earlierLabel] != false
                        sectionExpanded[earlierLabel] = !wasExpanded
                    }
                )

                item {
                    Spacer(modifier = Modifier.height(120.dp))
                }
            }
        }
    }

    if (showClearDialog) {
        com.quackify.compose.sheets.DeleteConfirmDialog(
            title = stringResource(R.string.clear_listening_history),
            message = stringResource(R.string.clear_listening_history_warning),
            confirmLabel = stringResource(R.string.clear_listening_history_confirm),
            onConfirm = { onClearHistory?.invoke() },
            onDismiss = { showClearDialog = false }
        )
    }

    val statSheetKind = openStat
    if (statSheetKind != null && stats != null) {
        StatsDetailSheet(
            kind = statSheetKind,
            stats = stats,
            onDismiss = { openStat = null }
        )
    }
}

/**
 * One rendered history row: a lone play, or a run of consecutive plays by the
 * same artist collapsed behind an expandable header naming the artist.
 */
private sealed interface HistoryEntry {
    data class Single(val track: TrackItem, val id: String) : HistoryEntry

    data class Group(
        val artist: String,
        val imageUrl: String?,
        val tracks: List<TrackItem>,
        val id: String,
    ) : HistoryEntry
}

private fun artistKey(track: TrackItem): String =
    track.artistUri.takeIf { it.isNotBlank() } ?: track.artist.lowercase()

/** Runs of 2+ consecutive plays by one artist become a group; singletons stay rows. */
private fun groupByArtist(tracks: List<TrackItem>): List<HistoryEntry> {
    val out = ArrayList<HistoryEntry>(tracks.size)
    var i = 0
    while (i < tracks.size) {
        val head = tracks[i]
        val key = artistKey(head)
        var j = i + 1
        while (j < tracks.size && artistKey(tracks[j]) == key) j++
        val run = tracks.subList(i, j)
        val id = "$i-${head.artistUri.ifBlank { head.artist }}"
        out += if (run.size >= 2) {
            HistoryEntry.Group(
                artist = head.artist,
                imageUrl = head.imageUrl,
                tracks = run.toList(),
                id = id,
            )
        } else {
            HistoryEntry.Single(head, id)
        }
        i = j
    }
    return out
}

private fun LazyListScope.historySection(
    label: String,
    entries: List<HistoryEntry>,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit,
    onTrackAddToQueue: (TrackItem) -> Unit,
    expandedGroups: SnapshotStateMap<String, Boolean>,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    if (entries.isEmpty()) return
    item(key = "section-$label") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .animateItem()
                .clickable(onClick = onToggle)
                .padding(top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = EncoreTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                ),
                modifier = Modifier.weight(1f)
            )
            Icon(
                painter = painterResource(
                    id = if (isExpanded) R.drawable.encore_icon_chevron_up_24
                    else R.drawable.encore_icon_chevron_down_24
                ),
                contentDescription = if (isExpanded) "Collapse $label" else "Expand $label",
                tint = EncoreColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    if (isExpanded) {
        entries.forEach { entry ->
            when (entry) {
                is HistoryEntry.Single -> item(key = "$label:row:${entry.id}") {
                    EncoreTrackRow(
                        trackNumber = null,
                        title = entry.track.title,
                        artist = entry.track.artist,
                        isExplicit = entry.track.isExplicit,
                        imageUrl = entry.track.imageUrl,
                        artistUri = entry.track.artistUri,
                        downloadUri = entry.track.uri,
                        isPlaying = isPlaying && matchesCurrent(entry.track.uri, currentTrackUri, entry.track.title, currentTrackTitle),
                        onClick = { onTrackSelect(entry.track) },
                        onMoreClick = { onTrackOptionsClick(entry.track) },
                        onAddToQueue = { onTrackAddToQueue(entry.track) },
                        modifier = Modifier.animateItem()
                    )
                }
                is HistoryEntry.Group -> item(key = "$label:group:${entry.id}") {
                    val groupKey = "$label:${entry.id}"
                    val expanded = expandedGroups[groupKey] == true
                    Box(modifier = Modifier.animateItem()) {
                        HistoryArtistGroup(
                            group = entry,
                            isExpanded = expanded,
                            onToggle = {
                                expandedGroups[groupKey] = !expanded
                            },
                            currentTrackTitle = currentTrackTitle,
                            currentTrackUri = currentTrackUri,
                            isPlaying = isPlaying,
                            onTrackSelect = onTrackSelect,
                            onTrackOptionsClick = onTrackOptionsClick,
                            onTrackAddToQueue = onTrackAddToQueue
                        )
                    }
                }
            }
        }
    }
}

/** Collapsed-by-default artist header that expands into the run of plays under it. */
@Composable
private fun HistoryArtistGroup(
    group: HistoryEntry.Group,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit,
    onTrackAddToQueue: (TrackItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EncoreArtworkImage(
                imageUrl = group.imageUrl,
                contentDescription = group.artist,
                modifier = Modifier.size(48.dp),
                shape = CircleShape
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.artist,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = EncoreColors.TextPrimary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${group.tracks.size} song" +
                        if (group.tracks.size == 1) "" else "s",
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary
                    ),
                    maxLines = 1
                )
            }
            Icon(
                painter = painterResource(
                    id = if (isExpanded) R.drawable.encore_icon_chevron_up_24
                    else R.drawable.encore_icon_chevron_down_24
                ),
                contentDescription = if (isExpanded) "Collapse ${group.artist}"
                else "Expand ${group.artist}",
                tint = EncoreColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (isExpanded) {
            group.tracks.forEach { track ->
                EncoreTrackRow(
                    trackNumber = null,
                    title = track.title,
                    artist = track.artist,
                    isExplicit = track.isExplicit,
                    imageUrl = track.imageUrl,
                    artistUri = track.artistUri,
                    downloadUri = track.uri,
                    isPlaying = isPlaying && matchesCurrent(track.uri, currentTrackUri, track.title, currentTrackTitle),
                    onClick = { onTrackSelect(track) },
                    onMoreClick = { onTrackOptionsClick(track) },
                    onAddToQueue = { onTrackAddToQueue(track) }
                )
            }
        }
    }
}

@Composable
private fun HistoryStatsSection(
    stats: HistoryStats,
    onStatClick: (HistoryStatKind) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
    ) {
        Text(
            text = stringResource(R.string.your_stats),
            style = EncoreTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                color = Color.White
            ),
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
        )
        Row(
            modifier = Modifier
                .height(IntrinsicSize.Min)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryStatCard(
                label = stringResource(R.string.minutes_played),
                value = formatMinutes(stats.totalPlayedMs),
                onClick = { onStatClick(HistoryStatKind.MINUTES_PLAYED) },
                modifier = Modifier.weight(1f)
            )
            HistoryStatCard(
                label = stringResource(R.string.listening_streak),
                value = daysLabel(stats.listenStreakDays),
                onClick = { onStatClick(HistoryStatKind.LISTENING_STREAK) },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .height(IntrinsicSize.Min)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryStatCard(
                label = stringResource(R.string.login_streak),
                value = daysLabel(stats.loginStreakDays),
                onClick = { onStatClick(HistoryStatKind.LOGIN_STREAK) },
                modifier = Modifier.weight(1f)
            )
            HistoryStatCard(
                label = stringResource(R.string.top_artist),
                value = stats.topArtistName.ifBlank { "—" },
                sub = playsLabel(stats.topArtistPlays),
                imageUrl = stats.topArtistImageUrl?.takeIf { it.isNotBlank() },
                imageShape = CircleShape,
                onClick = { onStatClick(HistoryStatKind.TOP_ARTIST) },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .height(IntrinsicSize.Min)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryStatCard(
                label = stringResource(R.string.top_playlist),
                value = stats.topPlaylistName.ifBlank { "—" },
                sub = playsLabel(stats.topPlaylistPlays),
                imageUrl = stats.topPlaylistImageUrl?.takeIf { it.isNotBlank() },
                imageShape = RoundedCornerShape(4.dp),
                onClick = { onStatClick(HistoryStatKind.TOP_PLAYLIST) },
                modifier = Modifier.weight(1f)
            )
            HistoryStatCard(
                label = stringResource(R.string.most_replayed),
                value = stats.topReplayTitle.ifBlank { "—" },
                sub = listOfNotNull(
                    stats.topReplayArtist.takeIf { it.isNotBlank() },
                    playsLabel(stats.topReplayPlays).takeIf { stats.topReplayPlays > 1 },
                ).joinToString(" · ").ifBlank { null },
                imageUrl = stats.topReplayImageUrl?.takeIf { it.isNotBlank() },
                imageShape = RoundedCornerShape(4.dp),
                onClick = { onStatClick(HistoryStatKind.MOST_REPLAYED) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HistoryStatCard(
    label: String,
    value: String,
    sub: String? = null,
    imageUrl: String? = null,
    imageShape: Shape? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .encoreCardSurface(RoundedCornerShape(EncoreCornerRadii.Larger2))
            // The hold is the tap's twin: a press held down reads as nothing
            // until the finger lifted, so a held card answered only after
            // release and read as dead. The long click fires the same detail
            // the tap does, while the finger is still down.
            .then(
                if (onClick != null) Modifier.combinedClickable(
                    onClick = onClick,
                    onLongClick = onClick
                ) else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (imageUrl != null && imageShape != null) {
            EncoreArtworkImage(
                imageUrl = imageUrl,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                shape = imageShape
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = EncoreTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sub != null) {
                Text(
                    text = sub,
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsDetailSheet(
    kind: HistoryStatKind,
    stats: HistoryStats,
    onDismiss: () -> Unit,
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
            val todayLabel = stringResource(R.string.today)
            val yesterdayLabel = stringResource(R.string.yesterday)
            val last7Label = stringResource(R.string.last_7_days)
            val previous7Label = stringResource(R.string.previous_7_days)
            when (kind) {
                HistoryStatKind.MINUTES_PLAYED -> MinutesPlayedDetail(
                    stats = stats,
                    todayLabel = todayLabel,
                    yesterdayLabel = yesterdayLabel,
                    last7Label = last7Label,
                    previous7Label = previous7Label,
                )
                HistoryStatKind.LISTENING_STREAK -> StreakDetail(
                    title = stringResource(R.string.listening_streak),
                    headline = daysLabel(stats.listenStreakDays),
                    activeDay = { dayKey -> (stats.daysMs[dayKey] ?: 0L) > 0L },
                    last7Label = last7Label,
                )
                HistoryStatKind.LOGIN_STREAK -> StreakDetail(
                    title = stringResource(R.string.login_streak),
                    headline = daysLabel(stats.loginStreakDays),
                    activeDay = { dayKey -> dayKey in stats.loginDays },
                    last7Label = last7Label,
                )
                HistoryStatKind.TOP_ARTIST -> TallyDetail(
                    title = stringResource(R.string.top_artist),
                    listTitle = stringResource(R.string.top_artists),
                    headline = stats.topArtistName,
                    sub = playsLabel(stats.topArtistPlays).takeIf { stats.topArtistPlays > 0 },
                    rows = stats.topArtists,
                )
                HistoryStatKind.TOP_PLAYLIST -> TallyDetail(
                    title = stringResource(R.string.top_playlist),
                    listTitle = stringResource(R.string.top_playlists),
                    headline = stats.topPlaylistName,
                    sub = playsLabel(stats.topPlaylistPlays).takeIf { stats.topPlaylistPlays > 0 },
                    rows = stats.topPlaylists,
                )
                HistoryStatKind.MOST_REPLAYED -> ReplaysDetail(
                    headline = stats.topReplayTitle,
                    sub = listOfNotNull(
                        stats.topReplayArtist.takeIf { it.isNotBlank() },
                        playsLabel(stats.topReplayPlays).takeIf { stats.topReplayPlays > 1 },
                    ).joinToString(" · ").ifBlank { null },
                    rows = stats.topReplays,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MinutesPlayedDetail(
    stats: HistoryStats,
    todayLabel: String,
    yesterdayLabel: String,
    last7Label: String,
    previous7Label: String,
) {
    StatsSheetTitle(stringResource(R.string.minutes_played))
    StatsSheetHeadline(formatMinutes(stats.totalPlayedMs))
    val weekdayFormat = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val days = (0..6).map { offset -> historyDay(offset, weekdayFormat) }
    val previousDays = (7..13).map { offset -> historyDay(offset, weekdayFormat) }
    StatsSheetRow(
        label = todayLabel,
        value = formatMinutes(stats.daysMs[days.first().key] ?: 0L),
        emphasized = true
    )
    Spacer(modifier = Modifier.height(16.dp))
    StatsSheetSectionLabel(last7Label)
    val maxMs = days.maxOf { stats.daysMs[it.key] ?: 0L }.coerceAtLeast(1L)
    days.asReversed().forEach { day ->
        StatsSheetDayRow(
            label = when (day.offset) {
                0 -> todayLabel
                1 -> yesterdayLabel
                else -> day.weekday
            },
            value = formatMinutes(stats.daysMs[day.key] ?: 0L),
            fraction = (stats.daysMs[day.key] ?: 0L).toFloat() / maxMs,
        )
    }
    Spacer(modifier = Modifier.height(16.dp))
    val weekMs = days.sumOf { stats.daysMs[it.key] ?: 0L }
    val previousWeekMs = previousDays.sumOf { stats.daysMs[it.key] ?: 0L }
    val delta = weekMs - previousWeekMs
    StatsSheetRow(label = last7Label, value = formatMinutes(weekMs))
    StatsSheetRow(label = previous7Label, value = formatMinutes(previousWeekMs))
    if (delta != 0L) {
        Text(
            text = formatMinutesDelta(delta),
            style = EncoreTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                color = if (delta > 0L) EncoreColors.Green else EncoreColors.TextSecondary
            ),
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun StreakDetail(
    title: String,
    headline: String,
    activeDay: (String) -> Boolean,
    last7Label: String,
) {
    StatsSheetTitle(title)
    StatsSheetHeadline(headline)
    Spacer(modifier = Modifier.height(16.dp))
    StatsSheetSectionLabel(last7Label)
    val weekdayFormat = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
    ) {
        (6 downTo 0).forEach { offset ->
            val day = historyDay(offset, weekdayFormat)
            val active = activeDay(day.key)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) EncoreColors.Green
                            else EncoreColors.TextSecondary.copy(alpha = 0.25f)
                        )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = day.weekday,
                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TallyDetail(
    title: String,
    listTitle: String,
    headline: String,
    sub: String?,
    rows: List<HistoryStatTally>,
) {
    StatsSheetTitle(title)
    StatsSheetHeadline(headline.ifBlank { "—" })
    if (sub != null) StatsSheetSub(sub)
    if (rows.isEmpty()) return
    Spacer(modifier = Modifier.height(16.dp))
    StatsSheetSectionLabel(listTitle)
    rows.forEachIndexed { index, tally ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.width(24.dp)
            )
            Text(
                text = tally.name,
                style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = playsLabel(tally.plays),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
    }
}

@Composable
private fun ReplaysDetail(
    headline: String,
    sub: String?,
    rows: List<HistoryReplay>,
) {
    StatsSheetTitle(stringResource(R.string.most_replayed))
    StatsSheetHeadline(headline.ifBlank { "—" })
    if (sub != null) StatsSheetSub(sub)
    if (rows.isEmpty()) return
    Spacer(modifier = Modifier.height(16.dp))
    rows.forEachIndexed { index, replay ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.width(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = replay.title,
                    style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (replay.artist.isNotBlank()) {
                    Text(
                        text = replay.artist,
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = playsLabel(replay.plays),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
    }
}

@Composable
private fun StatsSheetTitle(text: String) {
    Text(
        text = text,
        style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        modifier = Modifier.padding(bottom = 12.dp)
    )
}

@Composable
private fun StatsSheetHeadline(text: String) {
    Text(
        text = text,
        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun StatsSheetSub(text: String) {
    Text(
        text = text,
        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
    )
}

@Composable
private fun StatsSheetSectionLabel(text: String) {
    Text(
        text = text,
        style = EncoreTheme.typography.bodySmall.copy(
            fontWeight = FontWeight.SemiBold,
            color = EncoreColors.TextSecondary
        ),
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun StatsSheetRow(label: String, value: String, emphasized: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
                color = if (emphasized) EncoreColors.TextPrimary else EncoreColors.TextSecondary
            )
        )
        Text(
            text = value,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold,
                color = EncoreColors.TextPrimary
            )
        )
    }
}

@Composable
private fun StatsSheetDayRow(label: String, value: String, fraction: Float) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextPrimary)
            )
            Text(
                text = value,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(EncoreColors.TextSecondary.copy(alpha = 0.15f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(3.dp)
                    .background(EncoreColors.Green.copy(alpha = 0.85f))
            )
        }
    }
}

private data class HistoryDay(
    val offset: Int,
    val key: String,
    val weekday: String,
)

private fun historyDay(offset: Int, weekdayFormat: SimpleDateFormat): HistoryDay {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -offset)
    val key = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    return HistoryDay(offset, key, weekdayFormat.format(cal.time))
}

@Composable
private fun RecentlyPlayedSection(
    items: List<RecentItem>,
    loading: Boolean,
    failed: Boolean,
    onRetry: () -> Unit,
    onSelect: (RecentItem) -> Unit,
    bottomPadding: Dp
) {
    val todayLabel = stringResource(R.string.today)
    val yesterdayLabel = stringResource(R.string.yesterday)
    val earlierLabel = stringResource(R.string.earlier)
    val offline = rememberIsOffline().value
    val expandedContexts = remember { mutableStateMapOf<String, Boolean>() }
    val groups = remember(items, todayLabel, yesterdayLabel, earlierLabel) {
        groupRecentsByDay(items, todayLabel, yesterdayLabel, earlierLabel)
    }
    when {
        loading && items.isEmpty() -> TrackListSkeleton(
            rows = 9,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp)
        )

        offline && items.isEmpty() -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_cloud_off_24),
                    contentDescription = null,
                    tint = EncoreColors.TextSecondary,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.youre_offline),
                    style = EncoreTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.check_your_internet_connection_and_try_again),
                    style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.try_again),
                        color = EncoreColors.Green
                    )
                }
            }
        }

        failed && items.isEmpty() -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.recently_played_failed),
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = EncoreColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.try_again),
                        color = EncoreColors.Green
                    )
                }
            }
        }

        items.isEmpty() -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp)
                .padding(bottom = bottomPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.recently_played_empty),
                style = EncoreTheme.typography.bodyMedium.copy(
                    color = EncoreColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            )
        }

        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding
            )
        ) {
            var groupSeq = 0
            var rowSeq = 0
            groups.forEach { (label, dayItems) ->
                item(key = "recent-section-$label") {
                    Text(
                        text = label,
                        style = EncoreTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 8.dp)
                    )
                }
                val entries = groupRecentsByContext(dayItems)
                // The partner list keeps every play as its own row, so one
                // track can appear several times over a day — and the same
                // track played on two different days lands the same place in
                // two different day lists, so its uri alone is not a unique
                // key, and the day-local index is not either: both would
                // crash the LazyColumn on the next fling. The row's place in
                // the whole list makes the key unique; the list itself only
                // ever grows from the top, so a row's key stays put from the
                // moment it is first composed.
                entries.forEach { entry ->
                    when (entry) {
                        is RecentContextGroup -> {
                            val groupIndex = groupSeq++
                            val groupKey = "$label:ctx:$groupIndex"
                            item(key = "recent:$groupKey") {
                                RecentContextGroupRow(
                                    group = entry,
                                    isExpanded = expandedContexts[groupKey] == true,
                                    onToggle = { expandedContexts[groupKey] = !(expandedContexts[groupKey] == true) },
                                    onSelect = onSelect,
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                        is RecentSingle -> {
                            val rowIndex = rowSeq++
                            item(key = "recent:$rowIndex:${entry.item.uri}") {
                                RecentEntityRow(
                                    item = entry.item,
                                    onClick = { onSelect(entry.item) },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }
            item {
                Spacer(modifier = Modifier.height(120.dp))
            }
        }
    }
}

/**
 * One rendered recents row: a lone entry, or a parent source (a playlist,
 * Liked Songs, an artist) with the tracks the partner list nested under it —
 * collapsed behind an expandable header until tapped, the same shape the
 * local tab uses for artist runs, so both tabs teach one interaction.
 */
private sealed interface RecentEntry

private class RecentSingle(val item: RecentItem) : RecentEntry

private class RecentContextGroup(
    val parent: RecentItem,
    val items: List<RecentItem>,
) : RecentEntry

/**
 * Runs of the partner list's own grouping: a parent row heads a group and
 * the entries carrying its `group_id_N` belong to it. The parser already
 * lifted those attributes into `isGroupParent` and `groupKey`, so the walk
 * here only follows them — no more guessing contexts from album runs.
 */
private fun groupRecentsByContext(items: List<RecentItem>): List<RecentEntry> {
    val out = ArrayList<RecentEntry>(items.size)
    var i = 0
    while (i < items.size) {
        val head = items[i]
        if (!head.isGroupParent) {
            out += RecentSingle(head)
            i++
            continue
        }
        val children = ArrayList<RecentItem>()
        var j = i + 1
        while (j < items.size && items[j].groupKey == head.groupKey) {
            children += items[j]
            j++
        }
        if (children.isEmpty()) {
            out += RecentSingle(head)
        } else {
            out += RecentContextGroup(head, children)
        }
        i = j
    }
    return out
}

/**
 * An expandable source header in the recents tab: artwork, the source name,
 * what happened under it — kind, saved or played, how many entries — and the
 * same chevron flip the artist groups use. Expanded, it lists the entries
 * the partner list nested under that source.
 */
@Composable
private fun RecentContextGroupRow(
    group: RecentContextGroup,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (RecentItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EncoreArtworkImage(
                imageUrl = group.parent.imageUrl.takeIf { it.isNotBlank() },
                contentDescription = group.parent.title,
                modifier = Modifier.size(48.dp),
                shape = if (group.parent.kind == RecentItemKind.ARTIST) CircleShape else RoundedCornerShape(4.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.parent.title,
                    style = EncoreTheme.typography.bodyMediumBold.copy(
                        color = EncoreColors.TextPrimary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(
                        if (group.parent.kind == RecentItemKind.ARTIST) {
                            stringResource(R.string.artist)
                        } else {
                            stringResource(R.string.playlist)
                        },
                        when (group.parent.action) {
                            RecentAction.SAVED -> stringResource(R.string.recent_saved)
                            RecentAction.PLAYED -> stringResource(R.string.played)
                            null -> null
                        },
                        pluralStringResource(R.plurals.song_count, group.items.size, group.items.size),
                    ).joinToString(" • "),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    maxLines = 1
                )
            }
            Icon(
                painter = painterResource(
                    id = if (isExpanded) R.drawable.encore_icon_chevron_up_24
                    else R.drawable.encore_icon_chevron_down_24
                ),
                contentDescription = if (isExpanded) {
                    stringResource(R.string.collapse_group, group.parent.title)
                } else {
                    stringResource(R.string.expand_group, group.parent.title)
                },
                tint = EncoreColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (isExpanded) {
            group.items.forEach { recent ->
                RecentEntityRow(
                    item = recent,
                    onClick = { onSelect(recent) }
                )
            }
        }
    }
}

@Composable
private fun RecentEntityRow(
    item: RecentItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val subtitle = when (item.kind) {
        RecentItemKind.ARTIST -> stringResource(R.string.artist)
        RecentItemKind.PLAYLIST -> listOfNotNull(
            item.subtitle.takeIf { it.isNotBlank() },
            stringResource(R.string.playlist),
        ).joinToString(" • ")
        RecentItemKind.TRACK -> item.subtitle
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        EncoreArtworkImage(
            imageUrl = item.imageUrl.takeIf { it.isNotBlank() },
            contentDescription = item.title,
            modifier = Modifier.size(48.dp),
            shape = if (item.kind == RecentItemKind.ARTIST) CircleShape else RoundedCornerShape(4.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.kind == RecentItemKind.TRACK && item.explicit) {
                        EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                    }
                    Text(
                        text = subtitle,
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (item.kind == RecentItemKind.TRACK && item.durationMs > 0L) {
            Text(
                text = formatTrackLength(item.durationMs),
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
        }
    }
}

private fun groupRecentsByDay(
    items: List<RecentItem>,
    todayLabel: String,
    yesterdayLabel: String,
    earlierLabel: String,
): List<Pair<String, List<RecentItem>>> {
    val calendar = java.util.Calendar.getInstance()
    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
    calendar.set(java.util.Calendar.MINUTE, 0)
    calendar.set(java.util.Calendar.SECOND, 0)
    calendar.set(java.util.Calendar.MILLISECOND, 0)
    val startOfToday = calendar.timeInMillis
    val startOfYesterday = startOfToday - 24L * 60 * 60 * 1000
    val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
    val groups = LinkedHashMap<String, MutableList<RecentItem>>()
    items.forEach { item ->
        val label = when {
            item.addedAtMs >= startOfToday -> todayLabel
            item.addedAtMs >= startOfYesterday -> yesterdayLabel
            item.addedAtMs > 0L -> dateFormat.format(Date(item.addedAtMs))
            else -> earlierLabel
        }
        groups.getOrPut(label) { mutableListOf() }.add(item)
    }
    return groups.map { it.key to it.value }
}

private fun formatMinutes(totalMs: Long): String {
    val minutes = totalMs / 60_000L
    return when {
        minutes >= 60L -> "${minutes / 60L}h ${minutes % 60L}m"
        else -> "$minutes min"
    }
}

private fun formatMinutesDelta(deltaMs: Long): String {
    val minutes = kotlin.math.abs(deltaMs) / 60_000L
    val body = when {
        minutes >= 60L -> "${minutes / 60L}h ${minutes % 60L}m"
        else -> "${minutes} min"
    }
    return if (deltaMs >= 0L) "+$body" else "-$body"
}

@Composable
private fun daysLabel(days: Int): String =
    pluralStringResource(R.plurals.day_count, days, days)

@Composable
private fun playsLabel(plays: Int): String =
    pluralStringResource(R.plurals.play_count, plays, formatCount(plays.toLong()))
