package com.quackify.compose.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import com.quackify.compose.screens.LocalSystemBarsMode
import com.quackify.compose.screens.SystemBarsMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.R
import com.quackify.compose.format.parseHexColor
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.pureBlackEdge
import com.quackify.compose.downloads.ThinDownloadBar
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How long the play button must be held before its long-press action
 * fires. Deliberately slower than the platform long-press timeout: the
 * hold is an explicit gesture with its own progress ring, and the ring
 * completes the moment this clock runs out.
 */
private const val PLAY_HOLD_DURATION_MS = 1_400L

/** How fast a released ring settles back down, regardless of how far it filled. */
private const val PLAY_HOLD_SETTLE_MS = 450

/**
 * Supports the optional shuffle badge (11dp) at the bottom-right corner used in playlist headers.
 * A button with a long-press action also carries a progress ring just
 * outside its circle while it is held: the ring fills over the full 1.4s
 * hold, completing the moment the hold's own timer fires the action —
 * with a haptic tick as it lands — and releases settle back down with
 * their own ease.
 */
@Composable
fun EncorePlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    iconSize: Dp = 26.dp,
    backgroundColor: Color = EncoreColors.Green,
    iconColor: Color = EncoreColors.PureBlack,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) EncoreAnimation.PressedScale else EncoreAnimation.DefaultScale,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator
        ),
        label = "playBtnScale"
    )
    val effectiveBackground =
        if (!enabled || isLoading) backgroundColor.copy(alpha = 0.32f) else backgroundColor

    val holdProgress = remember { Animatable(0f) }
    val holdable = onLongClick != null && !isLoading && enabled
    val haptics = LocalHapticFeedback.current
    // The callbacks are read through rememberUpdatedState so the hold
    // gesture below is never restarted (and a held press never dropped)
    // when a recomposition hands the button fresh lambdas.
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    // The gesture's suspend work (the hold timer, the interaction emits)
    // runs on the composition scope: the pointer loop itself is a
    // restricted suspend scope that may only await pointers.
    val gestureScope = rememberCoroutineScope()
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val buttonSizePx = with(LocalDensity.current) { Size(size.toPx(), size.toPx()) }
    // The ring marks the full 1.4s hold on its own clock: it completes the
    // instant the gesture below fires the action.
    LaunchedEffect(isPressed, holdable) {
        if (!holdable) {
            holdProgress.snapTo(0f)
            return@LaunchedEffect
        }
        if (isPressed) {
            holdProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = PLAY_HOLD_DURATION_MS.toInt(),
                    easing = LinearEasing
                )
            )
        } else {
            holdProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = PLAY_HOLD_SETTLE_MS,
                    easing = FastOutSlowInEasing
                )
            )
        }
    }

    Box(modifier = modifier) {
        if (holdable) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val progress = holdProgress.value
                        if (progress <= 0.005f) return@drawBehind
                        val stroke = 3.dp.toPx()
                        val radius = this.size.minDimension / 2f + 4.dp.toPx() + stroke / 2f
                        drawArc(
                            color = Color.White,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(radius * 2f, radius * 2f),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .scale(scale)
                .shadow(elevation = 8.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(effectiveBackground)
                .then(
                    when {
                        holdable -> Modifier
                            // The hold runs on its own 1.4s clock, not the
                            // platform long-press timeout, so the gesture is
                            // detected by hand: press interactions feed the
                            // scale and the ring, the action fires (with a
                            // haptic tick) exactly when the ring completes,
                            // and a quick release stays a plain tap. A finger
                            // that slides off the button, or a scrolling list
                            // that steals the drag, cancels the hold quietly.
                            .semantics {
                                onClick(action = { currentOnClick(); true })
                                onLongClick(action = {
                                    currentOnLongClick?.invoke() ?: return@onLongClick false
                                    true
                                })
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val press = PressInteraction.Press(down.position)
                                    gestureScope.launch { interactionSource.emit(press) }
                                    var holdFired = false
                                    val holdJob = gestureScope.launch {
                                        delay(PLAY_HOLD_DURATION_MS)
                                        holdFired = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        currentOnLongClick?.invoke()
                                    }
                                    var upChange: PointerInputChange? = null
                                    var cancelled = false
                                    while (upChange == null && !cancelled) {
                                        // Final pass: whatever another handler
                                        // took in the earlier passes (a list
                                        // scrolling under the finger) is
                                        // visible here.
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: break
                                        if (!change.pressed) {
                                            upChange = change
                                            break
                                        }
                                        val outOfBounds = change.position.x < -touchSlop ||
                                            change.position.x > buttonSizePx.width + touchSlop ||
                                            change.position.y < -touchSlop ||
                                            change.position.y > buttonSizePx.height + touchSlop
                                        if (change.isConsumed || outOfBounds) {
                                            cancelled = true
                                            break
                                        }
                                    }
                                    holdJob.cancel()
                                    val endsThePress = upChange != null && !cancelled
                                    gestureScope.launch {
                                        interactionSource.emit(
                                            if (endsThePress) {
                                                PressInteraction.Release(press)
                                            } else {
                                                PressInteraction.Cancel(press)
                                            }
                                        )
                                    }
                                    // A plain tap: released in place before the
                                    // hold ran out, with nobody else claiming
                                    // the release. Once the hold has fired, the
                                    // lift only ends the press.
                                    if (upChange != null && !cancelled && !holdFired && !upChange.isConsumed) {
                                        currentOnClick()
                                    }
                                }
                            }
                        // A hold exists but the button is loading: inert.
                        onLongClick != null -> Modifier
                        else -> Modifier.clickable(
                            enabled = !isLoading && enabled,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize),
                color = iconColor.copy(alpha = 0.45f),
                strokeWidth = 2.5.dp,
                strokeCap = StrokeCap.Round
            )
        } else {
            val iconRes = if (isPlaying) R.drawable.encore_icon_pause_24 else R.drawable.encore_icon_play_24
            Crossfade(
                targetState = iconRes,
                animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                label = "playPauseCrossfade"
            ) { targetIcon ->
                Icon(
                    painter = painterResource(id = targetIcon),
                    contentDescription = if (isPlaying) "Pause" else stringResource(R.string.play),
                    tint = if (enabled) iconColor else iconColor.copy(alpha = 0.4f),
                    modifier = Modifier.size(iconSize)
                )
            }
        }

        // A long-press affordance: when the button carries one, a small
        // album badge sits at its corner so the extra gesture is visible
        // before it is found by accident. Held a beat, the badge itself
        // leans in.
        if (onLongClick != null && !isLoading && enabled) {
            val badgeScale by animateFloatAsState(
                targetValue = if (isPressed) 1.15f else 1f,
                animationSpec = tween(
                    durationMillis = EncoreAnimation.ButtonDuration,
                    easing = EncoreAnimation.ButtonInterpolator
                ),
                label = "playBtnLongPressBadgeScale"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(1.dp)
                    .scale(badgeScale)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.encore_icon_album_24),
                    contentDescription = stringResource(R.string.play_button_long_press_hint),
                    tint = Color.Black,
                    modifier = Modifier.size(9.dp)
                )
            }
        }
        }
    }
}

/**
 */
@Composable
fun EncoreIconButton(
    iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    tint: Color = EncoreColors.TextSecondary,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp,
    isActive: Boolean = false,
    activeTint: Color = EncoreColors.Green,
    isLoading: Boolean = false,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) EncoreAnimation.PressedScale else EncoreAnimation.DefaultScale,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator
        ),
        label = "iconBtnScale"
    )
    val effectiveTint = when {
        !enabled -> EncoreColors.TextDisabled
        isActive -> activeTint
        else -> tint
    }

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .combinedClickable(
                enabled = enabled && !isLoading,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize * 0.8f),
                color = EncoreColors.TextDisabled,
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round
            )
        } else {
            Crossfade(
                targetState = iconRes,
                animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                label = "iconButtonCrossfade"
            ) { targetIcon ->
                Icon(
                    painter = painterResource(id = targetIcon),
                    contentDescription = contentDescription,
                    tint = effectiveTint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

/**
 */
@Composable
fun EncoreChip(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgAnim by animateColorAsState(
        targetValue = if (isSelected) EncoreColors.Green else EncoreColors.Card,
        label = "chipBg"
    )
    val textAnim by animateColorAsState(
        targetValue = if (isSelected) EncoreColors.PureBlack else EncoreColors.TextPrimary,
        label = "chipText"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgAnim)
            .then(
                if (isSelected) Modifier
                else Modifier.pureBlackEdge(RoundedCornerShape(16.dp))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            style = EncoreTheme.typography.bodySmallBold.copy(color = textAnim)
        )
    }
}

/**
 * - 12dp x 12dp bounding box (matches @dimen/encore_play_indicator_default_size)
 * - 3 vertical bars (width 2dp, spacing 2dp, corner radius 1dp)
 * - 1250ms cycle with the same keyframed heights, interpolated from one
 *   0..1 phase that is read only in the draw phase
 * - Fixed 2dp bars when paused, with no animation running
 */
@Composable
fun EncorePlayIndicator(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = EncoreColors.GreenLight,
    size: Dp = 12.dp
) {
    val phase: State<Float>? = if (isPlaying) {
        rememberInfiniteTransition(label = "encoreEqualizer").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "equalizerPhase"
        )
    } else {
        null
    }

    androidx.compose.foundation.Canvas(modifier = modifier.size(size)) {
        val barWidth = 2.dp.toPx()
        val corner = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())
        val gap = ((this.size.width - barWidth * 3f) / 2f).coerceAtLeast(0f)
        val p = phase?.value
        for (bar in 0 until 3) {
            val heightDp = if (p == null) 2f else equalizerBarHeight(EQUALIZER_KEYFRAMES[bar], p)
            val h = heightDp.dp.toPx().coerceAtMost(this.size.height)
            drawRoundRect(
                color = color,
                topLeft = Offset(bar * (barWidth + gap), this.size.height - h),
                size = Size(barWidth, h),
                cornerRadius = corner
            )
        }
    }
}

private val EQUALIZER_KEYFRAMES = arrayOf(
    floatArrayOf(8f, 2f, 8f, 5f, 11f, 8f),
    floatArrayOf(11f, 8f, 5f, 8f, 2f, 11f),
    floatArrayOf(5f, 8f, 2f, 11f, 8f, 5f),
)

private fun equalizerBarHeight(frames: FloatArray, phase: Float): Float {
    val position = phase.coerceIn(0f, 1f) * (frames.size - 1)
    val index = position.toInt().coerceAtMost(frames.size - 2)
    val fraction = position - index
    return frames[index] + (frames[index + 1] - frames[index]) * fraction
}

/**
 * a small rounded gray square with a tiny bold stringResource(R.string.explicit_badge). Kept deliberately smaller
 * than the surrounding text so it never visually outweighs the track title.
 */
@Composable
fun EncoreExplicitTag(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    cornerRadius: Dp = 2.dp,
    fontSize: TextUnit = 9.sp,
    background: Color = EncoreColors.TextSecondary,
    tint: Color = EncoreColors.PureBlack
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.explicit_badge),
            style = EncoreTheme.typography.tagLabel.copy(
                fontSize = fontSize,
                lineHeight = fontSize,
                letterSpacing = 0.sp,
                color = tint
            )
        )
    }
}

/**
 */
@Composable
fun EncoreTrackRow(
    trackNumber: Int?,
    title: String,
    artist: String,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    isExplicit: Boolean = false,
    hasVideo: Boolean = false,
    imageUrl: String? = null,
    saved: Boolean? = null,
    artistUri: String = "",
    onLikeToggle: (() -> Unit)? = null,
    onLikeLongClick: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    playable: Boolean = true,
    /** The track's uri, so the row can wear its download's thin progress bar. */
    downloadUri: String? = null
) {
    val isBanned = com.quackify.compose.bans.ArtistBans.isBanned(artistUri)
    // The hide-blocked setting drops the row outright instead of dimming it.
    if (isBanned && com.quackify.compose.bans.ArtistBans.hideBlocked) return@EncoreTrackRow
    val isDimmed = isBanned || !playable
    SwipeToQueueBox(
        onAddToQueue = onAddToQueue?.takeIf { !isBanned },
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clickable(enabled = !isBanned, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (trackNumber != null) {
                Box(
                    modifier = Modifier.width(28.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (isPlaying) {
                        EncorePlayIndicator(
                            isPlaying = true,
                            color = EncoreColors.Green,
                            size = 14.dp
                        )
                    } else {
                        Text(
                            text = trackNumber.toString(),
                            style = EncoreTheme.typography.bodyMedium.copy(
                                color = if (isDimmed) EncoreColors.TextSecondary.copy(alpha = 0.55f)
                                else EncoreColors.TextSecondary
                            )
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .graphicsLayer { alpha = if (isDimmed) 0.4f else 1f },
                    contentAlignment = Alignment.Center
                ) {
                    EncoreArtworkImage(
                        imageUrl = imageUrl,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 4.dp
                    )
                    if (isPlaying) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            EncorePlayIndicator(
                                isPlaying = true,
                                color = EncoreColors.Green,
                                size = 16.dp
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
            }

            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = title,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isPlaying -> EncoreColors.Green
                            isDimmed -> EncoreColors.TextSecondary.copy(alpha = 0.55f)
                            else -> EncoreColors.TextPrimary
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isExplicit) {
                        EncoreExplicitTag(modifier = Modifier.padding(end = 4.dp))
                    }
                    if (hasVideo) {
                        Icon(
                            painter = painterResource(R.drawable.encore_icon_video_24),
                            contentDescription = stringResource(R.string.music_video),
                            tint = EncoreColors.TextSecondary,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(14.dp)
                        )
                    }
                    Text(
                        text = artist,
                        style = EncoreTheme.typography.bodySmall.copy(
                            color = EncoreColors.TextSecondary.takeIf { !isDimmed }
                                ?: EncoreColors.TextSecondary.copy(alpha = 0.55f)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onLikeToggle != null && !isBanned && playable) {
                EncoreHeartButton(
                    isLiked = saved == true,
                    onLikeToggle = onLikeToggle,
                    onLikeLongClick = onLikeLongClick,
                    size = 36.dp,
                    iconSize = 20.dp
                )
            }

            EncoreIconButton(
                iconRes = R.drawable.encore_icon_more_android_24,
                contentDescription = stringResource(R.string.more_options_for, title),
                onClick = onMoreClick,
                size = 36.dp,
                iconSize = 20.dp
            )
        }
        // The flight's thin telltale: two dips of green along the row's
        // bottom edge, filling as the bytes land, with the flight's
        // percent riding at the bar's right end. An idle track shows
        // nothing at all.
        ThinDownloadBar(
            uri = downloadUri,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
        }
    }
}

enum class ShuffleMode {
    OFF,
    SHUFFLE,
    SMART_SHUFFLE;

    fun next(): ShuffleMode = when (this) {
        OFF -> SHUFFLE
        SHUFFLE -> SMART_SHUFFLE
        SMART_SHUFFLE -> OFF
    }
}

enum class RepeatMode {
    OFF,
    REPEAT_ALL,
    REPEAT_ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> REPEAT_ALL
        REPEAT_ALL -> REPEAT_ONE
        REPEAT_ONE -> OFF
    }
}

/**
 * Replicates `SmartShuffleButtonView.smali` with 3-way toggle (Off -> Shuffle -> Smart Shuffle)
 * and the active green indicator dot beneath the icon.
 */
@Composable
fun EncoreSmartShuffleButton(
    mode: ShuffleMode,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1.0f,
        label = "smartShuffleScale"
    )

    val isActive = mode != ShuffleMode.OFF
    val iconRes = if (mode == ShuffleMode.SMART_SHUFFLE) {
        R.drawable.encore_icon_shuffle_smart_24
    } else {
        R.drawable.encore_icon_shuffle_24
    }
    val tint = when {
        !enabled -> EncoreColors.TextDisabled
        isActive -> EncoreColors.Green
        else -> EncoreColors.TextSecondary
    }

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
                // The long-press is Smart Shuffle's own door — on from plain
                // shuffle, off back to it — so the tap stays a plain
                // on/off.
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = when (mode) {
                    ShuffleMode.OFF -> stringResource(R.string.shuffle_off)
                    ShuffleMode.SHUFFLE -> stringResource(R.string.shuffle_on)
                    ShuffleMode.SMART_SHUFFLE -> stringResource(R.string.smart_shuffle_on)
                },
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            if (isActive) {
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(EncoreColors.Green)
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

/**
 * Supports 3-way repeat toggle (Off -> Repeat All -> Repeat One)
 * with the authentic '1' badge icon and active green dot indicator.
 */
@Composable
fun EncoreRepeatButton(
    mode: RepeatMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1.0f,
        label = "repeatScale"
    )

    val isActive = mode != RepeatMode.OFF
    val iconRes = if (mode == RepeatMode.REPEAT_ONE) {
        R.drawable.encore_icon_repeat_once_24
    } else {
        R.drawable.encore_icon_repeat_24
    }
    val tint = when {
        !enabled -> EncoreColors.TextDisabled
        isActive -> EncoreColors.Green
        else -> EncoreColors.TextSecondary
    }

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = when (mode) {
                    RepeatMode.OFF -> stringResource(R.string.repeat_off)
                    RepeatMode.REPEAT_ALL -> stringResource(R.string.repeat_all_on)
                    RepeatMode.REPEAT_ONE -> stringResource(R.string.repeat_one_on)
                },
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            if (isActive) {
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(EncoreColors.Green)
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

/**
 * - On like: snaps to 0.80f -> animates to 1.30f (120ms tween) -> springs back to 1.0f (bouncy spring).
 * - Button press scale: uses EncoreAnimation.PressedScale and EncoreAnimation.ButtonInterpolator.
 * - Icon: smooth 150ms crossfade between outline and filled active heart.
 */
@Composable
fun EncoreHeartButton(
    isLiked: Boolean,
    onLikeToggle: () -> Unit,
    onLikeLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) EncoreAnimation.PressedScale else EncoreAnimation.DefaultScale,
        animationSpec = tween(
            durationMillis = EncoreAnimation.ButtonDuration,
            easing = EncoreAnimation.ButtonInterpolator
        ),
        label = "heartPressScale"
    )

    val bounceScale = remember { Animatable(1f) }
    var prevLiked by remember { mutableStateOf(isLiked) }

    LaunchedEffect(isLiked) {
        val wasLiked = prevLiked
        prevLiked = isLiked
        if (isLiked && !wasLiked) {
            bounceScale.snapTo(0.80f)
            bounceScale.animateTo(
                targetValue = 1.30f,
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)
            )
            bounceScale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        } else if (!isLiked && wasLiked) {
            bounceScale.snapTo(0.90f)
            bounceScale.animateTo(
                targetValue = 1.0f,
                animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing)
            )
        }
    }

    val totalScale = pressScale * bounceScale.value

    Box(
        modifier = modifier
            .size(size)
            .scale(totalScale)
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onLikeToggle,
                onLongClick = onLikeLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = isLiked,
            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
            label = "heartIconCrossfade"
        ) { liked ->
            Icon(
                painter = painterResource(
                    id = if (liked) R.drawable.encore_icon_heart_active_24 else R.drawable.encore_icon_heart_24
                ),
                contentDescription = if (liked) stringResource(R.string.remove_from_your_library) else stringResource(R.string.save_to_your_library),
                tint = if (liked) EncoreColors.Green else EncoreColors.TextSecondary,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Displays user avatar image when [avatarUrl] is provided, or a colored circle with the user's initial.
 * When [colorHex] carries the profile accent color it tints the placeholder so
 * every surface (top bar, drawer, sheets) matches the profile page.
 */
@Composable
fun EncoreProfileAvatar(
    userDisplayName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    avatarUrl: String? = null,
    size: Dp = 36.dp,
    backgroundColor: Color = EncoreColors.CardElevated,
    colorHex: String = ""
) {
    val placeholderColor = parseHexColor(colorHex) ?: backgroundColor
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(placeholderColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (!avatarUrl.isNullOrBlank()) {
            EncoreArtworkImage(
                imageUrl = avatarUrl,
                contentDescription = userDisplayName,
                shape = CircleShape,
                fallbackColor = placeholderColor,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = (userDisplayName.trim().firstOrNull() ?: 'D').uppercaseChar().toString(),
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            )
        }
    }
}

@Composable
fun Modifier.animatedStatusBarsPadding(): Modifier {
    val mode = LocalSystemBarsMode.current
    val statusBarVisible = mode == SystemBarsMode.BOTH || mode == SystemBarsMode.STATUS_BAR_ONLY
    val target = if (statusBarVisible) {
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    } else {
        0.dp
    }
    val animated by animateDpAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "animatedStatusBarsPadding"
    )
    return this.padding(top = animated)
}

@Composable
fun Modifier.animatedNavigationBarsPadding(): Modifier {
    val mode = LocalSystemBarsMode.current
    val navBarVisible = mode == SystemBarsMode.BOTH || mode == SystemBarsMode.NAV_BAR_ONLY
    val target = if (navBarVisible) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }
    val animated by animateDpAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "animatedNavigationBarsPadding"
    )
    return this.padding(bottom = animated)
}


