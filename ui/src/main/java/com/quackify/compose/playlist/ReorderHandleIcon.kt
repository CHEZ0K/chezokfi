package com.quackify.compose.playlist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.quackify.compose.R
import com.quackify.compose.theme.EncoreColors

private val HANDLE_SIZE = 40.dp
private val HANDLE_ICON_BOX = 28.dp
private val HANDLE_ICON_SIZE = 20.dp
private val HANDLE_RING_STROKE = 2.dp
private val HANDLE_RING_GAP = 2.dp

private const val HANDLE_SETTLE_MS = 220
private const val HANDLE_BOB_DP = 2f
private const val HANDLE_BOB_MS = 520
private const val HANDLE_BOB_FADE_MS = 180
private const val HANDLE_ACTIVE_SCALE = 1.25f

/**
 * The three-bar drag handle of a reorderable row, wearing the whole
 * sorting feedback. Holding it fills a progress ring around the bars
 * over the platform's own long-press timeout — completing the very
 * moment the long-press drag takes over — while the row under the
 * finger is being sorted shows it plainly: the bars turn green, grow
 * with a spring and ride a quiet up-and-down bob until the drop, with
 * a haptic tick as the sorting begins.
 */
@Composable
fun ReorderHandleIcon(
    state: ReorderableLazyListState,
    key: Any,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = EncoreColors.TextSecondary,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val active = enabled && state.draggingItemKey == key
    var pressed by remember { mutableStateOf(false) }

    val holdProgress = remember { Animatable(0f) }
    val holdMillis = LocalViewConfiguration.current.longPressTimeoutMillis
    LaunchedEffect(pressed) {
        if (pressed) {
            holdProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(holdMillis.toInt(), easing = LinearEasing)
            )
        } else {
            holdProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(HANDLE_SETTLE_MS, easing = FastOutSlowInEasing)
            )
        }
    }
    LaunchedEffect(active) {
        if (active) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // The handle rides a quiet vertical bob while it is held or being
    // sorted, fading out to still when neither.
    val bobActive = pressed || active
    val bob by rememberInfiniteTransition(label = "handleBob").animateFloat(
        initialValue = -HANDLE_BOB_DP,
        targetValue = HANDLE_BOB_DP,
        animationSpec = infiniteRepeatable(
            animation = tween(HANDLE_BOB_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "handleBobY"
    )
    val bobAmount by animateFloatAsState(
        targetValue = if (bobActive) 1f else 0f,
        animationSpec = tween(HANDLE_BOB_FADE_MS),
        label = "handleBobAmount"
    )
    val scale by animateFloatAsState(
        targetValue = if (active) HANDLE_ACTIVE_SCALE else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "handleScale"
    )

    Box(
        modifier = modifier
            .size(HANDLE_SIZE)
            .then(if (enabled) Modifier.dragHandle(state, key) else Modifier)
            // The drag above only wakes after its own long press; this
            // tracker just watches the press, never consuming, so the ring
            // fills while the bars are held and empties the moment the
            // drag — or anything else — claims the finger.
            .then(
                if (enabled) {
                    Modifier.pointerInput(key) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            pressed = true
                            waitForUpOrCancellation()
                            pressed = false
                        }
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(HANDLE_ICON_BOX)
                .graphicsLayer {
                    translationY = bob * bobAmount.dp.toPx()
                    scaleX = scale
                    scaleY = scale
                }
                .drawBehind {
                    val progress = holdProgress.value
                    if (progress <= 0.005f) return@drawBehind
                    val stroke = HANDLE_RING_STROKE.toPx()
                    val radius = size.minDimension / 2f + HANDLE_RING_GAP.toPx() + stroke / 2f
                    drawArc(
                        color = Color.White,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.encore_icon_sort_24),
                contentDescription = contentDescription,
                tint = if (!enabled) EncoreColors.TextDisabled
                else if (active) EncoreColors.Green else tint,
                modifier = Modifier.size(HANDLE_ICON_SIZE)
            )
        }
    }
}
