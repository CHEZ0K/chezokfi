package com.quackify.compose.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.alpha
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.quackify.compose.R
import com.quackify.compose.components.EncoreExplicitTag
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncorePlayIndicator
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.playlist.EditableTrackItem
import com.quackify.compose.playlist.ReorderHandleIcon
import com.quackify.compose.playlist.ReorderableLazyListState
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.playlist.rememberReorderableLazyListState
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource

/**
 * - stringResource(R.string.now_playing) item with animated Encore equalizer indicator
 * - "Next in queue" section: the rows the user queued (provider "queue",
 *   is_queued true), reorderable among themselves, with a Clear queue
 *   action riding the section header
 * - "Next from: [Context]" section: the context rows the machine itself
 *   plays next, reorderable among themselves; the arrangement the sheet
 *   leaves standing is written back through onQueueSet for server lists
 *   and the local files queue alike
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EncoreQueueSheet(
    currentTrackTitle: String,
    currentTrackArtist: String,
    currentTrackCoverUrl: String? = null,
    currentTrackIsExplicit: Boolean = false,
    queueSourceContext: String, // e.g. "Today's Top Hits"
    userQueue: List<TrackItem>,
    nextFromContext: List<TrackItem>,
    busy: Boolean = false,
    onDismissRequest: () -> Unit,
    onTrackSelect: (TrackItem) -> Unit,
    onRemoveFromQueue: (TrackItem) -> Unit = {},
    onHideRecommendation: (TrackItem) -> Unit = {},
    onReorderQueue: (List<TrackItem>) -> Unit = {},
    onReorderContext: (List<TrackItem>) -> Unit = {},
    onClearQueue: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val queueRows = remember(userQueue) { userQueue.toQueueRows("q") }
    val originalQueueOrder = remember(userQueue) { userQueue.map { it.uri } }
    val contextRows = remember(nextFromContext) { nextFromContext.toQueueRows("c") }
    val originalContextOrder = remember(nextFromContext) { nextFromContext.map { it.uri } }
    val currentOnReorder by rememberUpdatedState(onReorderQueue)
    val currentOnReorderContext by rememberUpdatedState(onReorderContext)
    val reorderState = rememberReorderableLazyListState(
        listState = listState,
        onMove = { fromIndex, toIndex ->
            val visible = listState.layoutInfo.visibleItemsInfo
            val fromId = visible.firstOrNull { it.index == fromIndex }?.key
            val toId = visible.firstOrNull { it.index == toIndex }?.key
            // The two sections reorder independently: a row only ever moves
            // inside its own section, never across the divide between them.
            val fromQueue = queueRows.indexOfFirst { it.id == fromId }
            val toQueue = queueRows.indexOfFirst { it.id == toId }
            if (fromQueue >= 0 && toQueue >= 0 && fromQueue != toQueue) {
                queueRows.add(toQueue, queueRows.removeAt(fromQueue))
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return@rememberReorderableLazyListState
            }
            val fromContext = contextRows.indexOfFirst { it.id == fromId }
            val toContext = contextRows.indexOfFirst { it.id == toId }
            if (fromContext >= 0 && toContext >= 0 && fromContext != toContext) {
                contextRows.add(toContext, contextRows.removeAt(fromContext))
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        },
        onDragEnd = {
            val tracks = queueRows.map { it.track }
            if (tracks.map { it.uri } != originalQueueOrder) currentOnReorder(tracks)
            val contextTracks = contextRows.map { it.track }
            if (contextTracks.map { it.uri } != originalContextOrder) currentOnReorderContext(contextTracks)
        }
    )

    EncoreModalBottomSheet(
        onDismissRequest = onDismissRequest,
        properties = BackNotDismissSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Background,
        contentColor = EncoreColors.TextPrimary,
        shape = RoundedCornerShape(topStart = EncoreCornerRadii.Larger3, topEnd = EncoreCornerRadii.Larger3),
        dragHandle = null,
        modifier = modifier
    ) {
        BackHandler { onDismissRequest() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.85f)
                .animatedStatusBarsPadding()
                .animatedNavigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EncoreIconButton(
                    iconRes = R.drawable.encore_icon_chevron_down_24,
                    contentDescription = stringResource(R.string.collapse_queue),
                    onClick = onDismissRequest,
                    size = 40.dp,
                    iconSize = 24.dp,
                    tint = EncoreColors.TextPrimary
                )

                Text(
                    text = stringResource(R.string.queue),
                    style = EncoreTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )

                Spacer(modifier = Modifier.size(40.dp))
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                item(key = "now_playing") {
                    Text(
                        text = stringResource(R.string.now_playing),
                        style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter2),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EncoreArtworkImage(
                            imageUrl = currentTrackCoverUrl,
                            contentDescription = currentTrackTitle,
                            modifier = Modifier.size(48.dp),
                            cornerRadius = EncoreCornerRadii.Base
                        )

                        Spacer(modifier = Modifier.width(EncoreSpacers.Tighter))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentTrackTitle,
                                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.Green),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (currentTrackIsExplicit) {
                                    EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                                }
                                Text(
                                    text = currentTrackArtist,
                                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        EncorePlayIndicator(
                            isPlaying = true,
                            color = EncoreColors.Green,
                            size = 14.dp
                        )
                    }

                    Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                }

                if (queueRows.isNotEmpty()) {
                    item(key = "queue_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.next_in_queue),
                                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.clear_queue),
                                style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary),
                                modifier = Modifier
                                    .alpha(if (busy) 0.55f else 1f)
                                    .clickable(enabled = !busy, onClick = onClearQueue)
                            )
                        }
                    }

                    itemsIndexed(queueRows, key = { _, row -> row.id }) { _, row ->
                        val track = row.track
                        val isDragging = reorderState.draggingItemKey == row.id
                        QueueTrackRow(
                            track = track,
                            showDragHandle = true,
                            busy = busy,
                            onSelect = { onTrackSelect(track) },
                            onRemove = if (track.isEnhanced) null else ({ onRemoveFromQueue(track) }),
                            onHide = if (track.isEnhanced) ({ onHideRecommendation(track) }) else null,
                            reorderState = reorderState,
                            itemId = row.id,
                            modifier = if (isDragging) {
                                Modifier
                                    .zIndex(10f)
                                    .graphicsLayer {
                                        translationY = reorderState.draggedDistance.value
                                        shadowElevation = 16f
                                    }
                            } else {
                                Modifier.animateItem()
                            }
                        )
                    }
                }

                if (contextRows.isNotEmpty()) {
                    item(key = "context_header") {
                        Text(
                            text = when {
                                queueSourceContext.isNotBlank() -> "Next from: $queueSourceContext"
                                else -> stringResource(R.string.next_up)
                            },
                            style = EncoreTheme.typography.bodySmallBold.copy(color = EncoreColors.TextSecondary),
                            modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                        )
                    }

                    itemsIndexed(contextRows, key = { _, row -> row.id }) { _, row ->
                        val track = row.track
                        val isDragging = reorderState.draggingItemKey == row.id
                        QueueTrackRow(
                            track = track,
                            showDragHandle = true,
                            busy = busy,
                            onSelect = { onTrackSelect(track) },
                            onRemove = if (track.isEnhanced) null else ({ onRemoveFromQueue(track) }),
                            onHide = if (track.isEnhanced) ({ onHideRecommendation(track) }) else null,
                            reorderState = reorderState,
                            itemId = row.id,
                            modifier = if (isDragging) {
                                Modifier
                                    .zIndex(10f)
                                    .graphicsLayer {
                                        translationY = reorderState.draggedDistance.value
                                        shadowElevation = 16f
                                    }
                            } else {
                                Modifier.animateItem()
                            }
                        )
                    }
                }

                if (queueRows.isNotEmpty() || contextRows.isNotEmpty()) {
                    item(key = "queue_bottom") {
                        Spacer(modifier = Modifier.height(EncoreSpacers.Base))
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    track: TrackItem,
    showDragHandle: Boolean,
    busy: Boolean = false,
    onSelect: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    reorderState: ReorderableLazyListState,
    itemId: Any,
    modifier: Modifier = Modifier
) {
    val isBanned = com.quackify.compose.bans.ArtistBans.isBanned(track.artistUri)
    // The hide-blocked setting drops the row outright instead of dimming it.
    if (isBanned && com.quackify.compose.bans.ArtistBans.hideBlocked) return@QueueTrackRow
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (busy) 0.55f else 1f)
            .clickable(enabled = !isBanned && !busy, onClick = onSelect)
            .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter2),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EncoreArtworkImage(
            imageUrl = track.imageUrl,
            contentDescription = track.title,
            modifier = Modifier.size(44.dp),
            cornerRadius = EncoreCornerRadii.Base
        )

        Spacer(modifier = Modifier.width(EncoreSpacers.Tighter))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = EncoreTheme.typography.bodyMediumBold.copy(
                    color = if (isBanned) EncoreColors.TextSecondary.copy(alpha = 0.55f)
                    else EncoreColors.TextPrimary
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.isExplicit) {
                    EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                }
                if (track.isEnhanced) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_enhance_badge_16),
                        contentDescription = stringResource(R.string.smart_shuffle_recommendation),
                        tint = EncoreColors.Green,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(12.dp)
                    )
                }
                Text(
                    text = track.artist,
                    style = EncoreTheme.typography.bodySmall.copy(
                        color = EncoreColors.TextSecondary.takeIf { !isBanned }
                            ?: EncoreColors.TextSecondary.copy(alpha = 0.55f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (onHide != null) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_minus_alt_24,
                contentDescription = stringResource(R.string.hide_recommendation),
                onClick = onHide,
                size = 36.dp,
                iconSize = 18.dp,
                tint = EncoreColors.Green,
                enabled = !busy
            )
        }

        if (onRemove != null) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_x_24,
                contentDescription = stringResource(R.string.remove_from_queue),
                onClick = onRemove,
                size = 36.dp,
                iconSize = 18.dp,
                tint = EncoreColors.TextSecondary,
                enabled = !busy
            )
        }

        if (showDragHandle) {
            ReorderHandleIcon(
                state = reorderState,
                key = itemId,
                contentDescription = stringResource(R.string.reorder),
                enabled = !busy
            )
        }
    }
}

private fun List<TrackItem>.toQueueRows(prefix: String): MutableList<EditableTrackItem> {
    val seen = HashMap<String, Int>()
    val rows = map { track ->
        val base = track.uid.ifBlank { track.uri.ifBlank { track.title } }
        val occurrence = seen.getOrDefault(base, 0)
        seen[base] = occurrence + 1
        EditableTrackItem("${prefix}_${base}_$occurrence", track)
    }
    return mutableStateListOf<EditableTrackItem>().apply { addAll(rows) }
}
