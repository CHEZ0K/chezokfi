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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.quackify.compose.downloads.TrackDownloads
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.EncoreExplicitTag
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.format.formatExactCount
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource

/**
 * - 112dp artwork thumbnail with 8dp rounded corners
 * - Centered title & artist metadata
 * - Quick action row: Add to queue
 * - Vertical action list: taste-profile exclude, Go to artist, Go to album, Show credits, Share
 * - Grapple dimensions: 36dp x 4dp with 10dp vertical margin
 * - Background: #242424 (bg_page_bottom_sheet_color)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsSheet(
    track: TrackItem?,
    isOpen: Boolean,
    onDismiss: () -> Unit,
    streamCount: Long? = null,
    onAddToQueue: () -> Unit = {},
    canAddToQueue: Boolean = true,
    /** Whether the credited artist is verified, for the badge beside its name. */
    artistVerified: Boolean = false,
    onPlayNext: (() -> Unit)? = null,
    onViewArtist: (String, String) -> Unit = { _, _ -> },
    onViewAlbum: (String, String) -> Unit = { _, _ -> },
    onViewShow: () -> Unit = {},
    onViewEpisode: () -> Unit = {},
    onShare: () -> Unit = {},
    /** Whether the Share row is offered; hidden for playback that cannot share a link. */
    showShare: Boolean = true,
    onShowCredits: () -> Unit = {},
    canvasAvailable: Boolean = false,
    isCanvasEnabled: Boolean = false,
    onCanvasToggle: () -> Unit = {},
    canvasResolution: Int = 1080,
    onCanvasResolutionClick: () -> Unit = {},
    lyricsUnderCoverAvailable: Boolean = false,
    isLyricsUnderCoverEnabled: Boolean = true,
    onLyricsUnderCoverToggle: () -> Unit = {},
    /** Whether the "lyrics card below the player" row is offered at all. */
    showLyricsCardRow: Boolean = false,
    isLyricsCardEnabled: Boolean = true,
    onLyricsCardToggle: () -> Unit = {},
    /** The transcript twin of the card row, offered on episodes only. */
    showTranscriptCardRow: Boolean = false,
    isTranscriptCardEnabled: Boolean = true,
    onTranscriptCardToggle: () -> Unit = {},
    /** null while the taste-profile check is still loading (row hidden). */
    isTasteExcluded: Boolean? = null,
    onToggleTasteExclusion: (Boolean) -> Unit = {},
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onSongRadio: (() -> Unit)? = null,
    onSleepTimerClick: (() -> Unit)? = null,
    sleepTimer: SleepTimerOption? = null,
    /** Opens the "Save in" picker; null hides the row (non-track entities). */
    onAddToPlaylist: (() -> Unit)? = null,
    /** Queues the track for a YTM-only download; null hides the row. */
    onDownload: (() -> Unit)? = null,
    /** Shows the audio pipeline row; the caller gates it to the now-playing three-dot on tracks. */
    showAudioPipeline: Boolean = false,
    onAudioPipeline: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!isOpen || track == null) return

    val isEpisode = track.uri.startsWith("spotify:episode:")
    val hasSpotifyMeta = track.uri.startsWith("spotify:track:")

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = BackNotDismissSheet,
        sheetState = sheetState,
        containerColor = EncoreColors.Card,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        },
        modifier = modifier
    ) {
        BackHandler { onDismiss() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.85f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .animatedNavigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EncoreArtworkImage(
                imageUrl = track.imageUrl,
                contentDescription = track.title,
                cornerRadius = 8.dp,
                modifier = Modifier.size(112.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = track.title,
                style = EncoreTheme.typography.titleLarge.copy(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = EncoreColors.TextPrimary
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            ) {
                if (track.isExplicit) {
                    EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                }
                Text(
                    text = track.artist,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        color = EncoreColors.TextSecondary
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (artistVerified) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_verified_check_active_24),
                        contentDescription = stringResource(R.string.verified_artist),
                        tint = EncoreColors.Green,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            streamCount?.takeIf { it > 0L }?.let { plays ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.plays_count, formatExactCount(plays)),
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(enabled = canAddToQueue) {
                            onDismiss()
                            onAddToQueue()
                        }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_add_to_queue_24),
                        contentDescription = stringResource(R.string.add_to_queue),
                        tint = if (canAddToQueue) EncoreColors.TextPrimary else EncoreColors.TextPrimary.copy(alpha = 0.4f),
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.add_to_queue),
                        style = EncoreTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            color = if (canAddToQueue) EncoreColors.TextSecondary else EncoreColors.TextSecondary.copy(alpha = 0.4f)
                        )
                    )
                }

                if (onPlayNext != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable(enabled = canAddToQueue) {
                                onDismiss()
                                onPlayNext()
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_play_next_24),
                            contentDescription = stringResource(R.string.play_next),
                            tint = if (canAddToQueue) EncoreColors.TextPrimary else EncoreColors.TextPrimary.copy(alpha = 0.4f),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.play_next),
                            style = EncoreTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                color = if (canAddToQueue) EncoreColors.TextSecondary else EncoreColors.TextSecondary.copy(alpha = 0.4f)
                            )
                        )
                    }
                }
            }

            HorizontalDivider(
                color = Color.White.copy(alpha = 0.1f),
                thickness = 1.dp,
                modifier = Modifier.padding(vertical = 16.dp)
            )

            // The action list runs alphabetically, A-Z, the way the
            // Settings pages sort: every row below sits where its label
            // spells. Toggle rows are placed by their base label (the
            // "Turn off …" branch), so a row never jumps positions when
            // its state flips. The canvas video pair is the one break: its
            // resolution row sits right under its own toggle instead of
            // spelling under the C's, because the two rows are one setting.
            if (onAddToPlaylist != null && track.uri.startsWith("spotify:track:")) {
                ContextMenuRowItem(
                    title = stringResource(R.string.add_to_playlist),
                    iconRes = R.drawable.encore_icon_add_to_playlist_24,
                    onClick = {
                        onDismiss()
                        onAddToPlaylist()
                    }
                )
            }

            if (showAudioPipeline) {
                ContextMenuRowItem(
                    title = stringResource(R.string.audio_pipeline),
                    iconRes = R.drawable.encore_icon_audio_24,
                    onClick = {
                        onDismiss()
                        onAudioPipeline()
                    }
                )
            }

            // A landed copy in the Local Files index retires the row: a
            // track that already sits on the device has nothing left to
            // download, so the door hides instead of inviting a second copy.
            val registry = TrackDownloads.rememberRegistry(LocalContext.current)
            val alreadyLocal = registry.any { it.uri == track.uri }
            if (onDownload != null && !isEpisode && track.uri.startsWith("spotify:track:") && !alreadyLocal) {
                // The row flips to its cancellation while this very track's
                // download stands: "Download" for a track at rest, "Cancel
                // download" for one in flight. The label changes, the slot
                // does not — the row keeps its home in the alphabetical
                // list instead of jumping between "C" and "D" as the
                // download starts and lands.
                val flights by TrackDownloads.flights.collectAsState()
                val inFlight = flights.containsKey(track.uri)
                ContextMenuRowItem(
                    title = if (inFlight) {
                        stringResource(R.string.cancel_download)
                    } else {
                        stringResource(R.string.download)
                    },
                    iconRes = if (inFlight) {
                        R.drawable.encore_icon_x_24
                    } else {
                        R.drawable.encore_icon_download_24
                    },
                    onClick = {
                        onDismiss()
                        if (inFlight) {
                            TrackDownloads.cancel(track.uri)
                        } else {
                            onDownload()
                        }
                    }
                )
            }

            if (isTasteExcluded != null) {
                ContextMenuRowItem(
                    title = if (isTasteExcluded) {
                        stringResource(R.string.include_in_taste_profile)
                    } else {
                        stringResource(R.string.exclude_from_taste_profile)
                    },
                    iconRes = R.drawable.encore_icon_tune_24,
                    onClick = {
                        onDismiss()
                        onToggleTasteExclusion(!isTasteExcluded)
                    }
                )
            }

            if (!isEpisode && hasSpotifyMeta) {
                ContextMenuRowItem(
                    title = stringResource(R.string.go_to_album),
                    iconRes = R.drawable.encore_icon_album_24,
                    onClick = {
                        onDismiss()
                        onViewAlbum(track.albumName.ifBlank { track.title }, track.albumUri)
                    }
                )
            }

            if (!isEpisode && hasSpotifyMeta) {
                ContextMenuRowItem(
                    title = stringResource(R.string.go_to_artist),
                    iconRes = R.drawable.encore_icon_artist_24,
                    onClick = {
                        onDismiss()
                        onViewArtist(track.artist, track.artistUri)
                    }
                )
            }

            if (isEpisode) {
                ContextMenuRowItem(
                    title = stringResource(R.string.go_to_episode),
                    iconRes = R.drawable.encore_icon_audio_24,
                    onClick = {
                        onDismiss()
                        onViewEpisode()
                    }
                )
            }

            if (isEpisode) {
                ContextMenuRowItem(
                    title = stringResource(R.string.go_to_show),
                    iconRes = R.drawable.encore_icon_podcasts_24,
                    onClick = {
                        onDismiss()
                        onViewShow()
                    }
                )
            }

            if (onSongRadio != null && !isEpisode && hasSpotifyMeta) {
                ContextMenuRowItem(
                    title = stringResource(R.string.go_to_song_radio),
                    iconRes = R.drawable.encore_icon_radio_24,
                    onClick = {
                        onDismiss()
                        onSongRadio()
                    }
                )
            }

            if (onRemoveFromPlaylist != null) {
                ContextMenuRowItem(
                    title = stringResource(R.string.remove_from_this_playlist),
                    iconRes = R.drawable.encore_icon_minus_alt_24,
                    onClick = {
                        onDismiss()
                        onRemoveFromPlaylist()
                    }
                )
            }

            if (showShare) {
                ContextMenuRowItem(
                    title = stringResource(R.string.share),
                    iconRes = R.drawable.encore_icon_share_android_24,
                    onClick = {
                        onDismiss()
                        onShare()
                    }
                )
            }

            if (onSleepTimerClick != null) {
                val activeTimer = sleepTimer?.takeIf { it != SleepTimerOption.Off }
                ContextMenuRowItem(
                    title = if (activeTimer != null) {
                        stringResource(R.string.sleep_timer_with_duration, sleepTimerOptionLabel(activeTimer))
                    } else {
                        stringResource(R.string.sleep_timer)
                    },
                    iconRes = R.drawable.encore_icon_time_24,
                    iconTint = if (activeTimer != null) EncoreColors.Green else EncoreColors.TextPrimary,
                    textColor = if (activeTimer != null) EncoreColors.Green else EncoreColors.TextPrimary,
                    onClick = {
                        onDismiss()
                        onSleepTimerClick()
                    }
                )
            }

            if (canvasAvailable) {
                ContextMenuRowItem(
                    title = if (isCanvasEnabled) stringResource(R.string.turn_off_canvas) else stringResource(R.string.turn_on_canvas),
                    iconRes = if (isCanvasEnabled) {
                        R.drawable.encore_icon_video_24
                    } else {
                        R.drawable.encore_icon_video_outline_24
                    },
                    iconTint = if (isCanvasEnabled) EncoreColors.Green else EncoreColors.TextPrimary,
                    onClick = {
                        onDismiss()
                        onCanvasToggle()
                    }
                )
                ContextMenuRowItem(
                    title = stringResource(R.string.canvas_resolution),
                    iconRes = R.drawable.encore_icon_settings_24,
                    trailing = {
                        Text(
                            text = "${canvasResolution}p",
                            style = EncoreTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = EncoreColors.TextSecondary
                            )
                        )
                    },
                    onClick = {
                        onDismiss()
                        onCanvasResolutionClick()
                    }
                )
            }

            if (lyricsUnderCoverAvailable) {
                ContextMenuRowItem(
                    title = when {
                        isEpisode && isLyricsUnderCoverEnabled ->
                            stringResource(R.string.turn_off_transcript_under_cover)
                        isEpisode -> stringResource(R.string.turn_on_transcript_under_cover)
                        isLyricsUnderCoverEnabled -> stringResource(R.string.turn_off_lyrics_under_cover)
                        else -> stringResource(R.string.turn_on_lyrics_under_cover)
                    },
                    iconRes = R.drawable.encore_icon_mic_24,
                    iconTint = if (isLyricsUnderCoverEnabled) EncoreColors.Green else EncoreColors.TextPrimary,
                    onClick = {
                        onDismiss()
                        onLyricsUnderCoverToggle()
                    }
                )
            }

            // The card below the player is its own surface with its own row,
            // so the glanceable line above the title can stay while the
            // scrolling card goes. Episodes carry a transcript card instead,
            // which this switch does not touch — theirs sits below, its twin.
            if (showLyricsCardRow) {
                ContextMenuRowItem(
                    title = when {
                        isLyricsCardEnabled -> stringResource(R.string.turn_off_lyrics_card)
                        else -> stringResource(R.string.turn_on_lyrics_card)
                    },
                    iconRes = R.drawable.encore_icon_track_24,
                    iconTint = if (isLyricsCardEnabled) EncoreColors.Green else EncoreColors.TextPrimary,
                    onClick = {
                        onDismiss()
                        onLyricsCardToggle()
                    }
                )
            }

            // The episode mirror of the card row above: the transcript card
            // under the player gets the same three-dot switch the lyrics card
            // has, so a podcast can drop the scrolling card and keep the
            // glanceable line above the title too.
            if (showTranscriptCardRow) {
                ContextMenuRowItem(
                    title = when {
                        isTranscriptCardEnabled -> stringResource(R.string.turn_off_transcript_under_player)
                        else -> stringResource(R.string.turn_on_transcript_under_player)
                    },
                    iconRes = R.drawable.encore_icon_track_24,
                    iconTint = if (isTranscriptCardEnabled) EncoreColors.Green else EncoreColors.TextPrimary,
                    onClick = {
                        onDismiss()
                        onTranscriptCardToggle()
                    }
                )
            }

            if (!isEpisode && hasSpotifyMeta) {
                ContextMenuRowItem(
                    title = stringResource(R.string.view_song_credits),
                    iconRes = R.drawable.encore_icon_user_24,
                    onClick = {
                        onDismiss()
                        onShowCredits()
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun ContextMenuRowItem(
    title: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = EncoreColors.TextPrimary,
    textColor: Color = EncoreColors.TextPrimary,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = textColor
            ),
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}
