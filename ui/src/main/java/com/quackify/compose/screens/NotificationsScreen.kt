package com.quackify.compose.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.components.EncoreChip
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.EncorePlayButton
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.TrackListSkeleton
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.rememberBottomPadding
import androidx.compose.ui.res.stringResource
import com.quackify.backend.core.util.runSuspendCatching

data class EncoreNotification(
    val title: String,
    val subtitle: String,
    val timestamp: String,
    val isMusic: Boolean = true,
    val id: String = "",
    val isNew: Boolean = false,
    val imageUrl: String = "",
    val uri: String = "",
    val kind: String = ""
)

/**
 */
@Composable
fun NotificationsScreen(
    onBackClick: () -> Unit,
    onPlayClick: (EncoreNotification) -> Unit = {},
    onPlayAllClick: (() -> Unit)? = null,
    playAllInProgress: Boolean = false,
    notifications: List<EncoreNotification> = emptyList(),
    loading: Boolean = false,
    loadFailed: Boolean = false,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onRetry: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedFilterIndex by remember { mutableIntStateOf(0) }
    // The music-only switch drops the third chip and the episodes it would
    // filter for.
    val filters = buildList {
        add(stringResource(R.string.all))
        add(stringResource(R.string.music))
        if (!com.quackify.compose.PodcastOptions.hidden) {
            add(stringResource(R.string.podcasts_and_shows))
        }
    }
    val bottomPadding = rememberBottomPadding()

    val filtered = remember(
        selectedFilterIndex,
        notifications,
        com.quackify.compose.PodcastOptions.hidden,
    ) {
        val pool = if (com.quackify.compose.PodcastOptions.hidden) {
            notifications.filter { it.isMusic }
        } else {
            notifications
        }
        when (selectedFilterIndex) {
            1 -> pool.filter { it.isMusic }
            2 -> pool.filter { !it.isMusic }
            else -> pool
        }
    }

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
                text = stringResource(R.string.whats_new),
                style = EncoreTheme.typography.titleLarge.copy(fontSize = 20.sp)
            )

            // One tap walks every new release from the followed artists,
            // newest first — the whole point of the tab in a single play.
            val hasMusic = filtered.any { it.isMusic && it.uri.startsWith("spotify:album:") }
            if (hasMusic && onPlayAllClick != null) {
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(EncoreCornerRadii.FollowPill))
                        .background(EncoreColors.Green)
                        .clickable(enabled = !playAllInProgress) { onPlayAllClick() }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    if (playAllInProgress) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            painter = painterResource(id = R.drawable.encore_icon_play_16),
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.play_all),
                        style = EncoreTheme.typography.bodySmallBold.copy(color = Color.Black)
                    )
                }
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters.size) { index ->
                EncoreChip(
                    text = filters[index],
                    isSelected = selectedFilterIndex == index,
                    onClick = { selectedFilterIndex = index }
                )
            }
        }

        if (loading) {
            TrackListSkeleton(
                rows = 9,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 8.dp)
            )
        } else if (loadFailed && filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp)
                    .padding(bottom = bottomPadding),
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
                        text = stringResource(R.string.couldn_t_load_what_s_new),
                        style = EncoreTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.check_your_internet_connection_and_try_again),
                        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = onRetry) {
                        Text(text = stringResource(R.string.try_again), color = EncoreColors.Green)
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp)
                    .padding(bottom = bottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.you_re_all_caught_up),
                        style = EncoreTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.new_releases_from_the_artists_and_podcasts_you_f),
                        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    TextButton(onClick = onRetry) {
                        Text(text = stringResource(R.string.refresh), color = EncoreColors.Green)
                    }
                }
            }
        } else {
            val listState = rememberLazyListState()
            val itemCount = filtered.size
            val nearEnd by remember(itemCount) {
                derivedStateOf {
                    val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= itemCount - 4 && itemCount > 0
                }
            }
            LaunchedEffect(nearEnd, hasMore, loadingMore) {
                if (nearEnd && hasMore && !loadingMore) onLoadMore()
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding)
            ) {
                val newItems = filtered.filter { it.isNew }
                val earlierItems = filtered.filter { !it.isNew }
                if (newItems.isNotEmpty()) {
                    item(key = "whats_new_section_new") {
                        WhatsNewSectionHeader(text = stringResource(R.string.whats_new_section_new))
                    }
                }
                itemsIndexed(newItems, key = { index, item -> item.id.ifBlank { "new_${item.uri}_$index" } }) { _, item ->
                    WhatsNewRow(item = item, onPlayClick = onPlayClick)
                }
                if (earlierItems.isNotEmpty()) {
                    item(key = "whats_new_section_earlier") {
                        WhatsNewSectionHeader(
                            text = stringResource(R.string.earlier),
                            modifier = Modifier.padding(top = if (newItems.isEmpty()) 0.dp else 10.dp)
                        )
                    }
                }
                itemsIndexed(earlierItems, key = { index, item -> item.id.ifBlank { "earlier_${item.uri}_$index" } }) { _, item ->
                    WhatsNewRow(item = item, onPlayClick = onPlayClick)
                }
                if (hasMore) {
                    item(key = "whats_new_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = EncoreColors.Green,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(120.dp))
                }
            }
        }
    }
}

@Composable
private fun WhatsNewSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = EncoreTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            color = Color.White
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp)
    )
}

@Composable
private fun WhatsNewRow(
    item: EncoreNotification,
    onPlayClick: (EncoreNotification) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlayClick(item) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    Brush.linearGradient(
                        if (item.isMusic) listOf(Color(0xFF8D67AB), Color(0xFF1E3264))
                        else listOf(Color(0xFF006450), Color(0xFF1DB954))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (item.imageUrl.isNotBlank()) {
                EncoreArtworkImage(
                    imageUrl = item.imageUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 6.dp
                )
            } else {
                Icon(
                    painter = painterResource(
                        id = if (item.isMusic) R.drawable.encore_icon_album_24
                        else R.drawable.encore_icon_podcasts_24
                    ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = relativeTime(item.timestamp),
                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
            )
        }

        EncorePlayButton(
            isPlaying = false,
            onClick = { onPlayClick(item) },
            size = 36.dp,
            iconSize = 16.dp
        )
    }
}

@Composable
private fun relativeTime(iso: String): String {
    val at = runSuspendCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .parse(iso)?.time
    }.getOrNull() ?: return ""
    val minutes = (System.currentTimeMillis() - at) / 60000
    return when {
        minutes < 1 -> stringResource(R.string.just_now)
        minutes < 60 -> "${minutes}m ago"
        minutes < 60 * 24 -> "${minutes / 60}h ago"
        else -> "${minutes / (60 * 24)}d ago"
    }
}
