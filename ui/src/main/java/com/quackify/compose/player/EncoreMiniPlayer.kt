package com.quackify.compose.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quackify.backend.model.DeviceKind
import com.quackify.compose.R
import com.quackify.compose.components.EncoreExplicitTag
import com.quackify.compose.components.EncoreHeartButton
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.components.rememberSmoothColor
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreControlSizes
import com.quackify.compose.theme.EncoreCornerRadii
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreAppTheme
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.ThemeOptions
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.math.abs
import androidx.compose.ui.res.stringResource
import com.quackify.compose.sheets.DeviceIconOptions
import com.quackify.compose.sheets.DeviceIcons

private val MINI_PLAYER_BASE = Color(0xFF282828)
private const val MINI_PLAYER_TINT_STRENGTH = 0.22f
private const val MINI_PLAYER_MAX_LUMINANCE = 0.30f
private const val MINI_PLAYER_TINT_DURATION = 650

private fun miniPlayerTint(cover: Color, base: Color): Color {
    var tint = lerp(base, cover, MINI_PLAYER_TINT_STRENGTH)
    var guard = 0
    while (tint.luminance() > MINI_PLAYER_MAX_LUMINANCE && guard < 8) {
        tint = lerp(tint, base, 0.18f)
        guard++
    }
    return tint
}

/**
 * Supports swiping the track title/artist (CarouselView) to skip tracks with real-time translation and spring physics.
 */
private fun resolveDeviceIcon(kind: DeviceKind?): Int = DeviceIcons.of(kind)

@Composable
fun EncoreMiniPlayer(
    title: String,
    artist: String,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    progress: Float, // 0.0f to 1.0f
    isLiked: Boolean,
    onPlayPauseClick: () -> Unit,
    onLikeClick: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    onDeviceClick: () -> Unit,
    onBarClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipNextClick: () -> Unit = {},
    onSkipPreviousClick: () -> Unit = {},
    canSkipNext: Boolean = true,
    onSeekFraction: ((Float) -> Unit)? = null,
    connectedDeviceName: String? = null,
    connectedDeviceKind: DeviceKind? = null,
    /** The resolved icon of the device the stream lands on, when known. */
    connectedDeviceIconRes: Int? = null,
    isBluetoothDevice: Boolean = false,
    isRemoteDevice: Boolean = false,
    coverColor: Color = Color(0xFF5A3E85),
    coverUrl: String? = null,
    hasTrack: Boolean = true,
    isExplicit: Boolean = false,
    /** The playing track came in through a smart-shuffle recommendation. */
    isSmartShuffle: Boolean = false
) {
    val coroutineScope = rememberCoroutineScope()
    val titleOffsetX = remember { Animatable(0f) }
    var containerWidthPx by remember { mutableFloatStateOf(600f) }

    // The skips the swipe lands on, always the ones the latest composition
    // handed in: the drag detector holds its block for the life of the
    // player, and a callback it captured an eternity ago skips whatever
    // that eternity was pointing at.
    val skipNext by rememberUpdatedState(onSkipNextClick)
    val skipPrevious by rememberUpdatedState(onSkipPreviousClick)
    val nextAllowed by rememberUpdatedState(canSkipNext)

    // Pure black deepens the bar's tint only while the mesh shimmer plays
    // on top of it — the moving pools keep the bar readable against an
    // equally black background. Without the shimmer the bar keeps its
    // regular gray base, so it still reads as a card floating on the pure
    // black background instead of sinking into it.
    val pureBlackTint = ThemeOptions.pureBlack && AmbientOptions.miniMeshShimmer
    val dynamicTint by rememberSmoothColor(
        target = miniPlayerTint(
            coverColor,
            if (pureBlackTint) EncoreColors.PureBlack else MINI_PLAYER_BASE,
        ),
        durationMillis = MINI_PLAYER_TINT_DURATION
    )

    // The same mesh gradient shimmer the tablet fullscreen backdrop runs,
    // scaled to a bar: pools drift over the tint and a light pass crosses
    // it, so the mini player carries the artwork's colour in motion. The
    // Personalization toggle simply starves it of its clock.
    val meshPalette = rememberDeepFeelPalette(coverColor)
    val meshClock = if (AmbientOptions.miniMeshShimmer) rememberMiniMeshClock(running = isPlaying && hasTrack) else null

    LaunchedEffect(title) {
        if (!titleOffsetX.isRunning && titleOffsetX.value != 0f) {
            titleOffsetX.snapTo(0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EncoreControlSizes.FloatingPlayerMargin)
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(EncoreCornerRadii.Larger2))
            .clip(RoundedCornerShape(EncoreCornerRadii.Larger2))
            .background(dynamicTint)
            .miniMeshShimmer(
                palette = meshPalette,
                dominantColor = coverColor,
                clock = meshClock,
            )
            .clickable(onClick = onBarClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(EncoreControlSizes.FloatingPlayerHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    coroutineScope.launch {
                                        val offset = titleOffsetX.value
                                        val threshold = (containerWidthPx * 0.25f).coerceAtLeast(40f)
                                        val exitDistance = containerWidthPx.coerceAtLeast(200f)
                                        if (offset < -threshold && nextAllowed) {
                                            titleOffsetX.animateTo(-exitDistance, tween(160, easing = FastOutSlowInEasing))
                                            skipNext()
                                            titleOffsetX.snapTo(exitDistance)
                                            titleOffsetX.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                                        } else if (offset > threshold) {
                                            titleOffsetX.animateTo(exitDistance, tween(160, easing = FastOutSlowInEasing))
                                            skipPrevious()
                                            titleOffsetX.snapTo(-exitDistance)
                                            titleOffsetX.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                                        } else {
                                            titleOffsetX.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
                                        }
                                    }
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    coroutineScope.launch {
                                        titleOffsetX.snapTo(titleOffsetX.value + dragAmount)
                                    }
                                }
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    com.quackify.compose.components.EncoreArtworkImage(
                        imageUrl = coverUrl,
                        contentDescription = title,
                        shape = RoundedCornerShape(EncoreCornerRadii.Base),
                        fallbackColor = coverColor,
                        modifier = Modifier.size(EncoreControlSizes.FloatingPlayerCoverSize)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clipToBounds()
                            .onSizeChanged { size ->
                                if (size.width > 0) {
                                    containerWidthPx = size.width.toFloat()
                                }
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationX = titleOffsetX.value
                                    val alphaFraction = (titleOffsetX.value.absoluteValue / containerWidthPx.coerceAtLeast(1f))
                                    alpha = (1f - alphaFraction).coerceIn(0.15f, 1f)
                                }
                        ) {
                            val deviceRow = !connectedDeviceName.isNullOrBlank()
                            val badgesOnTitle = deviceRow || artist.isBlank()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (badgesOnTitle && isExplicit) {
                                    EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                                }
                                if (badgesOnTitle && isSmartShuffle) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.encore_icon_enhance_badge_16),
                                        contentDescription = stringResource(R.string.smart_shuffle_on),
                                        tint = EncoreColors.Green,
                                        modifier = Modifier
                                            .padding(end = 4.dp)
                                            .size(14.dp)
                                    )
                                }
                                Text(
                                    text = buildAnnotatedString {
                                        append(title)
                                        if (deviceRow && artist.isNotBlank()) {
                                            append(" \u2022 ")
                                            withStyle(SpanStyle(color = EncoreColors.TextSecondary)) {
                                                append(artist)
                                            }
                                        }
                                    },
                                    style = EncoreTheme.typography.bodySmallBold.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = EncoreColors.TextPrimary
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier
                                        .weight(1f)
                                        .basicMarquee(
                                            iterations = Int.MAX_VALUE,
                                            initialDelayMillis = 2000,
                                            velocity = 30.dp
                                        )
                                )
                            }
                            if (!deviceRow) {
                                if (artist.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                initialDelayMillis = 2000,
                                                velocity = 30.dp
                                            )
                                    ) {
                                        if (isExplicit) {
                                            EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                                        }
                                        // Same recommendation mark the fullscreen player
                                        // wears: a small sparkle left of the artist, or
                                        // left of the explicit tag when one is present.
                                        if (isSmartShuffle) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.encore_icon_enhance_badge_16),
                                                contentDescription = stringResource(R.string.smart_shuffle_on),
                                                tint = EncoreColors.Green,
                                                modifier = Modifier
                                                    .padding(end = 4.dp)
                                                    .size(14.dp)
                                            )
                                        }
                                        Text(
                                            text = artist,
                                            style = EncoreTheme.typography.bodySmall.copy(
                                                color = EncoreColors.TextSecondary
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip
                                        )
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .basicMarquee(
                                            iterations = Int.MAX_VALUE,
                                            initialDelayMillis = 2000,
                                            velocity = 30.dp
                                        )
                                ) {
                                    if (isBluetoothDevice || isRemoteDevice) {
                                        Icon(
                                            painter = painterResource(
                                                id = if (isBluetoothDevice) {
                                                    R.drawable.encore_icon_bluetooth_24
                                                } else {
                                                    R.drawable.encore_icon_connect_24
                                                }
                                            ),
                                            contentDescription = null,
                                            tint = EncoreColors.Green,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Text(
                                        text = connectedDeviceName,
                                        style = EncoreTheme.typography.marginal.copy(
                                            color = EncoreColors.Green
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                }
                            }
                        }
                    }
                }

                val hasConnectedDevice = !connectedDeviceName.isNullOrBlank()
                val connectIconRes = if (hasConnectedDevice) {
                    connectedDeviceIconRes ?: resolveDeviceIcon(connectedDeviceKind)
                } else {
                    // With nothing connected the button wears this phone's
                    // glyph, but the forced debug glyph answers here too, so
                    // the override can be eyeballed without a remote target.
                    DeviceIconOptions.forcedIcon() ?: R.drawable.encore_icon_device_mobile_24
                }
                val connectIconTint = if (hasConnectedDevice) EncoreColors.Green else Color.White

                EncoreIconButton(
                    iconRes = connectIconRes,
                    contentDescription = if (hasConnectedDevice) stringResource(R.string.connected_to_device, connectedDeviceName) else stringResource(R.string.connect_to_device),
                    onClick = onDeviceClick,
                    size = EncoreControlSizes.FloatingPlayerButtonSize,
                    iconSize = 20.dp,
                    tint = connectIconTint
                )

                EncoreHeartButton(
                    isLiked = isLiked,
                    onLikeToggle = onLikeClick,
                    onLikeLongClick = onLikeLongClick,
                    size = EncoreControlSizes.FloatingPlayerButtonSize,
                    iconSize = 22.dp
                )

                EncoreIconButton(
                    iconRes = if (isPlaying) R.drawable.encore_icon_pause_24 else R.drawable.encore_icon_play_24,
                    contentDescription = if (isPlaying) "Pause" else stringResource(R.string.play),
                    onClick = if (hasTrack) onPlayPauseClick else ({}),
                    size = EncoreControlSizes.FloatingPlayerButtonSize,
                    iconSize = 24.dp,
                    tint = if (hasTrack) EncoreColors.TextPrimary else EncoreColors.TextSecondary,
                    isLoading = isBuffering,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
        }

        // The seek line rides over the card's bottom edge as an
        // overlay rather than a row of the column, so its touch
        // area can be taller than the visible line.
        MiniSeekLine(
            progress = progress,
            onSeekFraction = onSeekFraction,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/**
 * The mini player's progress line, seekable. A finger on it thickens the
 * line so it is clear it is being moved; dragging left or right moves the
 * position and playback jumps there when the finger lifts. The touch
 * band is far taller than the 2dp line so the thin line can be hit; a
 * tap that never crosses the touch slop changes nothing (and does not
 * open the full player), and a cancelled drag is dropped.
 */
@Composable
private fun MiniSeekLine(
    progress: Float,
    onSeekFraction: ((Float) -> Unit)?,
    modifier: Modifier = Modifier
) {
    var seeking by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(0f) }

    // The gesture block restarts only when seekability itself turns, so
    // the progress and the seek it reads must be the live ones: a drag
    // starting from the first track's progress lands a fraction of a song
    // nobody is playing, and a seek through a callback captured an
    // eternity ago converts the fraction with the first track's duration —
    // or with none at all, and does nothing.
    val liveProgress by rememberUpdatedState(progress)
    val liveSeek by rememberUpdatedState(onSeekFraction)
    val thickness by animateDpAsState(
        targetValue = if (seeking) 5.dp else 2.dp,
        animationSpec = tween(120),
        label = "miniSeekThickness"
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(18.dp)
            .pointerInput(onSeekFraction != null) {
                if (onSeekFraction == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val start = liveProgress.coerceIn(0f, 1f)
                    val slop = viewConfiguration.touchSlop
                    var moved = false
                    fraction = start
                    seeking = true
                    try {
                        val finished = horizontalDrag(down.id) { change ->
                            val dx = change.position.x - down.position.x
                            if (!moved && abs(dx) > slop) moved = true
                            if (moved) {
                                fraction = (start + dx / size.width.toFloat().coerceAtLeast(1f))
                                    .coerceIn(0f, 1f)
                            }
                            change.consume()
                        }
                        // Seek before the line goes back to following
                        // playback, so it does not flick back.
                        if (finished && moved) liveSeek?.let { seek -> seek(fraction) }
                    } finally {
                        seeking = false
                    }
                }
            }
    ) {
        val p = if (seeking) fraction else progress.coerceIn(0f, 1f)
        val th = thickness.toPx()
        val top = size.height - th
        val radius = CornerRadius(th / 2f)
        drawRoundRect(
            color = EncoreColors.TextPrimary.copy(alpha = 0.25f),
            topLeft = Offset(0f, top),
            size = Size(size.width, th),
            cornerRadius = radius
        )
        drawRoundRect(
            color = EncoreColors.TextPrimary,
            topLeft = Offset(0f, top),
            size = Size(size.width * p, th),
            cornerRadius = radius
        )
    }
}
