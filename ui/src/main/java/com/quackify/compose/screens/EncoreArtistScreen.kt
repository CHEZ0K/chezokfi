package com.quackify.compose.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import com.quackify.compose.components.animatedStatusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.quackify.compose.R
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.matchesCurrent
import com.quackify.compose.components.matchesCurrentContext
import com.quackify.compose.components.EncorePlayButton
import com.quackify.compose.components.ShuffleMode
import com.quackify.backend.model.CityStat
import com.quackify.backend.model.ShelfItem
import com.quackify.compose.components.EncorePlayIndicator
import com.quackify.compose.components.ShimmerBlock
import com.quackify.compose.components.ShimmerHost
import com.quackify.compose.components.EncoreArtworkImage
import com.quackify.compose.components.SwipeToQueueBox
import com.quackify.compose.components.rememberSmoothColor
import com.quackify.compose.format.formatCount
import com.quackify.compose.playlist.TrackItem
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.rememberBottomPadding
import androidx.compose.ui.res.stringResource

data class ArtistRelease(
    val title: String,
    val year: String,
    val type: String, // stringResource(R.string.album) or stringResource(R.string.single)
    val color: Color = Color(0xFF333333),
    val imageUrl: String? = null,
    val uri: String = ""
)

data class PopularTrack(
    val track: TrackItem,
    val streamCount: String
)

private const val POPULAR_PREVIEW_COUNT = 5

/**
 * - Edge-to-edge Hero image banner with dynamic gradient
 * - Verified Artist badge with monthly listeners count
 * - Follow / Following pill button with animated state
 * - Continuous gliding play button docking into the top bar (ComposePlayButtonBehavior)
 * - Pinned overlay top bar (transparent at rest, solid heroColor when scrolled)
 * - Top 5 Popular tracks with track numbers, equalizer, stream count, and 3-dots
 * - Popular Releases carousel plus dedicated Albums and Singles & EPs carousels
 * - stringResource(R.string.gallery) photo strip and stringResource(R.string.about_the_artist) biography card
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EncoreArtistScreen(
    artistName: String,
    monthlyListeners: String,
    heroColor: Color = Color(0xFF7A1C28),
    popularTracks: List<PopularTrack>,
    releases: List<ArtistRelease>,
    /** The overview's dedicated albums group; falls back to splitting [releases]. */
    albums: List<ArtistRelease> = emptyList(),
    /** The overview's singles group (EPs included); falls back to splitting [releases]. */
    singles: List<ArtistRelease> = emptyList(),
    /** Related artists shelf (stringResource(R.string.fans_also_like)) from the overview. */
    relatedArtists: List<ShelfItem> = emptyList(),
    /** Albums the artist appears on, from the overview. */
    appearsOn: List<ShelfItem> = emptyList(),
    /** Playlists featuring the artist, from the overview. */
    featuring: List<ShelfItem> = emptyList(),
    /** Playlists the artist is discovered on, from the overview. */
    discoveredOn: List<ShelfItem> = emptyList(),
    /** The artist's own pinned item, from the overview's pinnedItem. */
    artistPick: ShelfItem? = null,
    /** The artist's own words about their pick, from the overview. */
    artistPickComment: String = "",
    currentTrackTitle: String,
    currentTrackUri: String,
    isPlaying: Boolean,
    shuffleMode: ShuffleMode = ShuffleMode.OFF,
    onShuffleToggleClick: (() -> Unit)? = null,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onTrackSelect: (TrackItem) -> Unit,
    onTrackOptionsClick: (TrackItem) -> Unit = {},
    onTrackLikeToggle: (TrackItem) -> Unit = {},
    onTrackLikeLongPress: ((TrackItem) -> Unit)? = null,
    onTrackAddToQueue: ((TrackItem) -> Unit)? = null,
    onArtistOptionsClick: () -> Unit = {},
    onReleaseClick: (ArtistRelease) -> Unit = {},
    onArtistClick: (String, String) -> Unit = { _, _ -> },
    onShelfClick: (String, String) -> Unit = { _, _ -> },
    onAboutClick: () -> Unit = {},
    onDiscographyClick: () -> Unit = {},
    onPlayAllClick: (newestFirst: Boolean) -> Unit = {},
    playAllInProgress: Boolean = false,
    modifier: Modifier = Modifier,
    headerImageUrl: String? = null,
    biography: String = "",
    verified: Boolean = false,
    followers: Long = 0L,
    worldRank: Int = 0,
    topCities: List<CityStat> = emptyList(),
    gallery: List<String> = emptyList(),
    isLoading: Boolean = false,
    loadFailed: Boolean = false,
    onRetry: () -> Unit = {},
    /** The artist's real follow state from the library; the pill only flips
     *  once addToLibrary/removeFromLibrary has answered. */
    isFollowing: Boolean = false,
    onFollowToggle: (Boolean) -> Unit = {},
    isBanned: Boolean = false,
    onUnbanClick: () -> Unit = {},
    contextUri: String = "",
    currentContextUri: String = ""
) {
    val rowBelongsToThisArtist = matchesCurrentContext(currentContextUri, contextUri)
    val density = LocalDensity.current
    var isShuffle by remember(contextUri) { mutableStateOf(false) }
    val realShuffle = onShuffleToggleClick != null && rowBelongsToThisArtist
    val shuffleActive = if (realShuffle) shuffleMode != ShuffleMode.OFF else isShuffle
    val bottomPadding = rememberBottomPadding()
    val listState = rememberLazyListState()

    val albumSection = albums.ifEmpty {
        releases.filter { it.type.equals("Album", ignoreCase = true) }
    }
    val singleSection = singles.ifEmpty {
        releases.filter { it.type.equals("Single", ignoreCase = true) || it.type.equals("EP", ignoreCase = true) }
    }
    var popularExpanded by remember { mutableStateOf(false) }
    val visiblePopular = if (popularExpanded) popularTracks else popularTracks.take(POPULAR_PREVIEW_COUNT)
    var playAllSheetOpen by remember { mutableStateOf(false) }
    val hasDiscography = albums.isNotEmpty() || singles.isNotEmpty() || releases.isNotEmpty()

    val isSplitPane = LocalIsSplitPane.current
    val statusBarTop = if (isSplitPane) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val toolbarHeight = 54.dp
    val toolbarBottom = statusBarTop + toolbarHeight
    val toolbarBottomPx = with(density) { toolbarBottom.toPx() }
    val playButtonSize = 52.dp
    val playButtonHalf = 26.dp
    val pinnedTop = toolbarBottom - playButtonHalf
    val pinnedTopPx = with(density) { pinnedTop.toPx() }
    val heroHeight = 360.dp
    val heroHeightPx = with(density) { heroHeight.toPx() }
    val heroScrollFraction by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) {
                (listState.firstVisibleItemScrollOffset / heroHeightPx).coerceIn(0f, 1f)
            } else {
                1f
            }
        }
    }
    val heroParallaxPx = -heroScrollFraction * heroHeightPx * 0.45f
    val heroFadeAlpha = (1f - (heroScrollFraction / 0.85f)).coerceIn(0f, 1f)

    val scrollPx by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 2000f
        }
    }
    var playButtonRestAnchorYInRoot by remember { mutableFloatStateOf(-1f) }

    val isPlayButtonSlotMeasured by remember {
        derivedStateOf { playButtonRestAnchorYInRoot > 0f }
    }
    val isHeaderOffScreen by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 }
    }
    val playButtonSlotYInRoot by remember {
        derivedStateOf {
            if (isHeaderOffScreen || playButtonRestAnchorYInRoot <= 0f) -1f else
                playButtonRestAnchorYInRoot - listState.firstVisibleItemScrollOffset
        }
    }

    val dockDistancePx by remember {
        derivedStateOf {
            if (isHeaderOffScreen) {
                0f
            } else if (isPlayButtonSlotMeasured) {
                (playButtonSlotYInRoot - pinnedTopPx).coerceAtLeast(0f)
            } else {
                with(density) { 300.dp.toPx() }
            }
        }
    }
    val dockThresholdPx = with(density) { 56.dp.toPx() }
    val dockFraction by remember {
        derivedStateOf { (dockDistancePx / dockThresholdPx).coerceIn(0f, 1f) }
    }

    val topBarThreeDotsAlpha by remember {
        derivedStateOf { if (isHeaderOffScreen) 0f else dockFraction }
    }
    val topBarTitleAlpha by remember {
        derivedStateOf {
            ((scrollPx - with(density) { 260.dp.toPx() }) / with(density) { 60.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    val topBarAlpha by remember {
        derivedStateOf { (scrollPx / with(density) { 180.dp.toPx() }).coerceIn(0f, 1f) }
    }
    val smoothHeroColor by rememberSmoothColor(target = heroColor)
    val topBarBgColor = smoothHeroColor.copy(alpha = topBarAlpha)
    val circleBtnAlpha = ((1f - topBarAlpha) * 0.35f).coerceIn(0f, 0.35f)

    val followBorderColor by animateColorAsState(
        targetValue = if (isFollowing) EncoreColors.Green else EncoreColors.TextSecondary,
        label = "followBorder"
    )
    val followTextColor by animateColorAsState(
        targetValue = if (isFollowing) EncoreColors.Green else EncoreColors.TextPrimary,
        label = "followText"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(EncoreColors.Background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
                .graphicsLayer {
                    translationY = heroParallaxPx
                    alpha = heroFadeAlpha
                }
        ) {
            if (headerImageUrl != null) {
                EncoreArtworkImage(
                    imageUrl = headerImageUrl,
                    contentDescription = artistName,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(smoothHeroColor),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        ShimmerHost {
                            ShimmerBlock(
                                modifier = Modifier.fillMaxSize(),
                                shape = RectangleShape,
                                base = smoothHeroColor,
                                highlight = smoothHeroColor.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.5f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.45f to Color.Transparent,
                                0.78f to EncoreColors.Background.copy(alpha = 0.8f),
                                1.0f to EncoreColors.Background
                            )
                        )
                    )
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding)
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                        .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Base),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Column {
                        Text(
                            text = artistName,
                            style = EncoreTheme.typography.headlineLarge.copy(
                                color = Color.White,
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1).sp,
                                lineHeight = 46.sp
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        if (verified) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(id = R.drawable.encore_icon_verified_check_active_24),
                                    contentDescription = stringResource(R.string.verified_artist),
                                    tint = Color(0xFF3D91F4),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.verified_artist),
                                    style = EncoreTheme.typography.bodySmall.copy(
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                        }

                        if (monthlyListeners.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.monthly_listeners_count, monthlyListeners),
                                style = EncoreTheme.typography.bodySmall.copy(
                                    color = Color(0xFFB3B3B3),
                                    fontSize = 13.sp
                                )
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Base),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EncoreSpacers.Tighter)
                    ) {
                        val latestRelease = releases.firstOrNull()
                        if (latestRelease?.imageUrl != null) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { onReleaseClick(latestRelease) }
                            ) {
                                EncoreArtworkImage(
                                    imageUrl = latestRelease.imageUrl,
                                    contentDescription = latestRelease.title,
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 4.dp
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(EncoreCornerRadii.FollowPill))
                                .border(1.dp, followBorderColor, RoundedCornerShape(EncoreCornerRadii.FollowPill))
                                .clickable { onFollowToggle(!isFollowing) }
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (isFollowing) stringResource(R.string.following) else stringResource(R.string.follow),
                                style = EncoreTheme.typography.bodySmallBold.copy(color = followTextColor)
                            )
                        }

                        // The artist options live in the top bar's three-dot
                        // only; a second one next to Follow offered nothing
                        // the top bar doesn't already reach.
                        if (isBanned) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onUnbanClick),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.encore_icon_ban_24),
                                    contentDescription = stringResource(R.string.blocked_artist_tap_to_allow),
                                    tint = EncoreColors.TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (realShuffle) onShuffleToggleClick()
                                    else isShuffle = !isShuffle
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(
                                    id = if (realShuffle && shuffleMode == ShuffleMode.SMART_SHUFFLE) {
                                        R.drawable.encore_icon_shuffle_smart_24
                                    } else {
                                        R.drawable.encore_icon_shuffle_24
                                    }
                                ),
                                contentDescription = stringResource(R.string.shuffle_artist),
                                tint = if (shuffleActive) EncoreColors.Green else EncoreColors.TextSecondary,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(playButtonSize)
                                .onGloballyPositioned { coords ->
                                    if (listState.firstVisibleItemIndex == 0) {
                                        val currentY = coords.positionInRoot().y
                                        playButtonRestAnchorYInRoot = currentY + listState.firstVisibleItemScrollOffset
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (!isPlayButtonSlotMeasured || playButtonSlotYInRoot > toolbarBottomPx) {
                                // A plain tap plays as before; a long press
                                // opens the discography sheet — "Play all"
                                // walks every album, single and EP through
                                // the queue, newest-first or by popularity.
                                // The long press lives on the button itself:
                                // a wrapper Box never sees the touch, the
                                // button's own clickable consumes it first.
                                if (playAllInProgress) {
                                    CircularProgressIndicator(
                                        color = EncoreColors.Green,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                } else {
                                    EncorePlayButton(
                                        isPlaying = isPlaying,
                                        onClick = onPlayPauseClick,
                                        enabled = !isBanned,
                                        size = playButtonSize,
                                        iconSize = 24.dp,
                                        onLongClick = if (hasDiscography) {
                                            { playAllSheetOpen = true }
                                        } else null
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.popular),
                    style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                    modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                )
            }

            if (isLoading && popularTracks.isEmpty()) {
                item { ArtistLoadingRows() }
            }

            itemsIndexed(visiblePopular) { index, popTrack ->
                val track = popTrack.track
                val isBanned = com.quackify.compose.bans.ArtistBans.isBanned(track.artistUri)
                // The hide-blocked setting drops the row outright instead of
                // dimming it.
                if (isBanned && com.quackify.compose.bans.ArtistBans.hideBlocked) return@itemsIndexed
                val isCurrentTrack =
                    rowBelongsToThisArtist && matchesCurrent(track.uri, currentTrackUri, track.title, currentTrackTitle)
                SwipeToQueueBox(
                    onAddToQueue = onTrackAddToQueue?.takeIf { !isBanned }?.let { handler -> { handler(track) } }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isBanned) { onTrackSelect(track) }
                            .padding(
                                horizontal = EncoreSpacers.Base,
                                vertical = EncoreSpacers.Tighter3
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(24.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (isCurrentTrack && isPlaying) {
                                EncorePlayIndicator(
                                    isPlaying = true,
                                    color = EncoreColors.Green,
                                    size = 12.dp
                                )
                            } else {
                                Text(
                                    text = "${index + 1}",
                                    style = EncoreTheme.typography.bodySmall.copy(
                                        fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrentTrack) EncoreColors.Green else EncoreColors.TextSecondary
                                    )
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF242424))
                                .graphicsLayer { alpha = if (isBanned) 0.4f else 1f },
                            contentAlignment = Alignment.Center
                        ) {
                            if (track.imageUrl != null) {
                                EncoreArtworkImage(
                                    imageUrl = track.imageUrl,
                                    contentDescription = track.title,
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 4.dp
                                )
                            } else {
                                Text("♫", color = Color.White, fontSize = 16.sp)
                            }
                        }

                        Spacer(modifier = Modifier.width(EncoreSpacers.Tighter2))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = EncoreTheme.typography.bodySmall.copy(
                                    fontSize = 14.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        isCurrentTrack -> EncoreColors.Green
                                        isBanned -> EncoreColors.TextSecondary.copy(alpha = 0.55f)
                                        else -> Color.White
                                    }
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (popTrack.streamCount.isNotBlank()) {
                                Text(
                                    text = popTrack.streamCount,
                                    style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                                    maxLines = 1
                                )
                            }
                        }

                        if (!isBanned) {
                            EncoreIconButton(
                                iconRes = if (track.saved == true) R.drawable.encore_icon_heart_active_24 else R.drawable.encore_icon_heart_24,
                                contentDescription = if (track.saved == true) stringResource(R.string.remove_from_liked_songs) else stringResource(R.string.add_to_liked_songs),
                                onClick = { onTrackLikeToggle(track) },
                                onLongClick = { onTrackLikeLongPress?.invoke(track) },
                                tint = if (track.saved == true) EncoreColors.Green else EncoreColors.TextSecondary,
                                size = 32.dp,
                                iconSize = 18.dp
                            )
                        }

                        EncoreIconButton(
                            iconRes = R.drawable.encore_icon_more_android_24,
                            contentDescription = stringResource(R.string.track_options),
                            onClick = { onTrackOptionsClick(track) },
                            tint = EncoreColors.TextSecondary,
                            size = 32.dp,
                            iconSize = 18.dp
                        )
                    }
                }
            }

            if (popularTracks.size > POPULAR_PREVIEW_COUNT) {
                item {
                    Text(
                        text = if (popularExpanded) stringResource(R.string.show_less) else stringResource(R.string.see_more),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { popularExpanded = !popularExpanded }
                            .padding(horizontal = EncoreSpacers.Base, vertical = 12.dp)
                    )
                }
            }

            if (loadFailed && !isLoading) {
                item {
                    ArtistLoadError(
                        title = stringResource(R.string.couldn_t_load_this_artist),
                        onRetry = onRetry
                    )
                }
            }

            if (artistPick != null) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.artist_pick),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )
                }
                item {
                    ArtistPickCard(
                        pick = artistPick,
                        comment = artistPickComment,
                        onClick = onShelfClick
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.popular_releases),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White)
                    )
                    Text(
                        text = stringResource(R.string.discography),
                        style = EncoreTheme.typography.bodyMedium.copy(
                            color = EncoreColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold
                        ),
                        modifier = Modifier.clickable { onDiscographyClick() }
                    )
                }
            }

            item { ArtistReleaseCarousel(releases, onReleaseClick) }

            if (albumSection.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.albums),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )
                }
                item { ArtistReleaseCarousel(albumSection, onReleaseClick) }
            }

            if (singleSection.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.singles_and_eps),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )
                }
                item { ArtistReleaseCarousel(singleSection, onReleaseClick) }
            }

            if (relatedArtists.isNotEmpty()) {
                item { ArtistShelfTitle(stringResource(R.string.fans_also_like)) }
                item { ArtistCircleRow(relatedArtists, onArtistClick) }
            }

            if (appearsOn.isNotEmpty()) {
                item { ArtistShelfTitle(stringResource(R.string.appears_on)) }
                item { ArtistShelfCardRow(appearsOn, onShelfClick) }
            }

            if (featuring.isNotEmpty()) {
                item { ArtistShelfTitle(stringResource(R.string.featuring)) }
                item { ArtistShelfCardRow(featuring, onShelfClick) }
            }

            if (discoveredOn.isNotEmpty()) {
                item { ArtistShelfTitle(stringResource(R.string.discovered_on)) }
                item { ArtistShelfCardRow(discoveredOn, onShelfClick) }
            }

            if (monthlyListeners.isNotBlank() || biography.isNotBlank() ||
                followers > 0L || worldRank > 0 || topCities.isNotEmpty()
            ) {
                item {
                    val aboutStatLine = listOfNotNull(
                        followers.takeIf { it > 0L }?.let { stringResource(R.string.follower_count, formatCount(it)) },
                        worldRank.takeIf { it > 0 }?.let { "#$it in the world" },
                    ).joinToString(" • ")
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.about),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EncoreSpacers.Base, vertical = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF242424))
                            .clickable { onAboutClick() }
                    ) {
                        Column {
                            gallery.firstOrNull()?.let { photo ->
                                EncoreArtworkImage(
                                    imageUrl = photo,
                                    contentDescription = artistName,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(132.dp),
                                    cornerRadius = 0.dp
                                )
                            }
                            Column(modifier = Modifier.padding(16.dp)) {
                                if (monthlyListeners.isNotBlank()) {
                                    Text(
                                        text = stringResource(R.string.monthly_listeners_count, monthlyListeners),
                                        style = EncoreTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    )
                                }
                                if (aboutStatLine.isNotBlank()) {
                                    if (monthlyListeners.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                    Text(
                                        text = aboutStatLine,
                                        style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
                                    )
                                }
                                if (topCities.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = stringResource(R.string.popular_in_cities, topCities.take(3).joinToString(", ") { it.city }),
                                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (biography.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = biography,
                                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            if (gallery.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.gallery),
                        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
                    )
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = EncoreSpacers.Base),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(gallery.take(10), key = { it }) { photo ->
                            Box(
                                modifier = Modifier
                                    .width(232.dp)
                                    .height(174.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF242424))
                            ) {
                                EncoreArtworkImage(
                                    imageUrl = photo,
                                    contentDescription = stringResource(R.string.artist_photo_cd, artistName),
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 8.dp
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(topBarBgColor)
                .then(if (isSplitPane) Modifier else Modifier.animatedStatusBarsPadding())
                .height(toolbarHeight)
                .padding(horizontal = 16.dp)
                .zIndex(10f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = circleBtnAlpha))
                    .clickable(onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_arrow_left_24),
                    contentDescription = stringResource(R.string.back),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = artistName,
                    style = EncoreTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 17.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { alpha = topBarTitleAlpha }
                )
            }

            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = circleBtnAlpha * topBarThreeDotsAlpha))
                        .clickable(onClick = onArtistOptionsClick)
                        .graphicsLayer { alpha = topBarThreeDotsAlpha },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.encore_icon_more_android_24),
                        contentDescription = stringResource(R.string.artist_options),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (isPlayButtonSlotMeasured && (playButtonSlotYInRoot <= toolbarBottomPx || isHeaderOffScreen)) {
            val targetY = if (isHeaderOffScreen || playButtonSlotYInRoot < pinnedTopPx) {
                pinnedTopPx
            } else {
                playButtonSlotYInRoot
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp)
                    .graphicsLayer {
                        translationY = targetY
                    }
                    .zIndex(20f)
            ) {
                EncorePlayButton(
                    isPlaying = isPlaying,
                    onClick = onPlayPauseClick,
                    enabled = !isBanned,
                    size = playButtonSize,
                    iconSize = 24.dp,
                    onLongClick = if (hasDiscography) {
                        { playAllSheetOpen = true }
                    } else null
                )
            }
        }

        // Long-pressing the play button opens this sheet: the discography
        // playthrough order lives here instead of a separate pill.
        if (playAllSheetOpen && hasDiscography) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { playAllSheetOpen = false },
                sheetState = sheetState,
                containerColor = EncoreColors.Card
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.play_all),
                        style = EncoreTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = EncoreColors.TextPrimary
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Text(
                        text = stringResource(R.string.play_all_discography),
                        style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SheetOptionRow(
                        iconRes = R.drawable.encore_icon_play_24,
                        title = stringResource(R.string.play_all_newest_first),
                        subtitle = "",
                        onClick = {
                            playAllSheetOpen = false
                            onPlayAllClick(true)
                        }
                    )
                    SheetOptionRow(
                        iconRes = R.drawable.encore_icon_play_24,
                        title = stringResource(R.string.play_all_most_popular),
                        subtitle = "",
                        onClick = {
                            playAllSheetOpen = false
                            onPlayAllClick(false)
                        }
                    )
                }
            }
        }
    }
}

/** One option row of the play-all sheet: leading icon, bold title, tap ripple. */
@Composable
private fun SheetOptionRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = EncoreColors.Green,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(
                text = title,
                style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextPrimary)
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.bodySmall.copy(color = EncoreColors.TextSecondary)
                )
            }
        }
    }
}

/** One release tile: 140dp cover, bold title, stringResource(R.string.type_year) line. */
@Composable
private fun ArtistReleaseCard(
    release: ArtistRelease,
    onReleaseClick: (ArtistRelease) -> Unit
) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable { onReleaseClick(release) }
    ) {
        Box(
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(release.color),
            contentAlignment = Alignment.Center
        ) {
            if (release.imageUrl != null) {
                EncoreArtworkImage(
                    imageUrl = release.imageUrl,
                    contentDescription = release.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 4.dp
                )
            } else {
                Text("♫", color = Color.White, fontSize = 36.sp)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = release.title,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                color = Color.White
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${release.type} • ${release.year}",
            style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary)
        )
    }
}

@Composable
private fun ArtistReleaseCarousel(
    releases: List<ArtistRelease>,
    onReleaseClick: (ArtistRelease) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = EncoreSpacers.Base),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(releases.distinctBy { it.uri }, key = { it.uri }) { release ->
            ArtistReleaseCard(release, onReleaseClick)
        }
    }
}

@Composable
private fun ArtistShelfTitle(text: String) {
    Spacer(modifier = Modifier.height(24.dp))
    Text(
        text = text,
        style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
        modifier = Modifier.padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter)
    )
}

/**
 * The artist's own pick: one wide card wearing the picked item's cover,
 * the artist's comment riding a scrim on the image, and the item's title
 * and subtitle underneath - the overview's pinnedItem, opened on a tap.
 */
@Composable
private fun ArtistPickCard(
    pick: ShelfItem,
    comment: String,
    onClick: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EncoreSpacers.Base)
            .clickable { onClick(pick.title, pick.uri) }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF242424))
        ) {
            EncoreArtworkImage(
                imageUrl = pick.imageUrl,
                contentDescription = pick.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 8.dp
            )
            if (comment.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)),
                                startY = 220f
                            )
                        )
                )
                Text(
                    text = comment,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = pick.title,
            style = EncoreTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, color = Color.White),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (pick.subtitle.isNotBlank()) {
            Text(
                text = pick.subtitle,
                style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArtistShelfCardRow(
    rows: List<ShelfItem>,
    onClick: (String, String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = EncoreSpacers.Base),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(rows) { row ->
            Column(
                modifier = Modifier
                    .width(140.dp)
                    .clickable { onClick(row.title, row.uri) }
            ) {
                Box(
                    modifier = Modifier
                        .size(140.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF242424))
                ) {
                    EncoreArtworkImage(
                        imageUrl = row.imageUrl,
                        contentDescription = row.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 4.dp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = row.title,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (row.subtitle.isNotBlank()) {
                    Text(
                        text = row.subtitle,
                        style = EncoreTheme.typography.marginal.copy(color = EncoreColors.TextSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistCircleRow(
    artists: List<ShelfItem>,
    onClick: (String, String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = EncoreSpacers.Base),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(artists) { artist ->
            Column(
                modifier = Modifier
                    .width(108.dp)
                    .clickable { onClick(artist.title, artist.uri) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(108.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF242424))
                ) {
                    EncoreArtworkImage(
                        imageUrl = artist.imageUrl,
                        contentDescription = artist.title,
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = artist.title,
                    style = EncoreTheme.typography.bodySmall.copy(color = Color.White),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ArtistLoadingRows() {
    ShimmerHost {
        Column(modifier = Modifier.fillMaxWidth()) {
            repeat(5) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EncoreSpacers.Base, vertical = EncoreSpacers.Tighter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShimmerBlock(
                        modifier = Modifier
                            .width(16.dp)
                            .height(12.dp),
                        shape = RoundedCornerShape(2.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    ShimmerBlock(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(4.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(12.dp),
                            shape = RoundedCornerShape(2.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        ShimmerBlock(
                            modifier = Modifier
                                .fillMaxWidth(0.35f)
                                .height(10.dp),
                            shape = RoundedCornerShape(2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistLoadError(title: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EncoreSpacers.Base, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = EncoreTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                color = Color.White
            ),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.try_again),
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                color = EncoreColors.Green
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onRetry)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
