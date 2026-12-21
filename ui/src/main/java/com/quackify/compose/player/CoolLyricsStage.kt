package com.quackify.compose.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.compose.theme.EncoreAnimation
import com.quackify.compose.theme.EncoreTheme
import kotlin.math.roundToInt
import com.quackify.backend.core.util.runSuspendCatching

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun CoolLyricsStage(
    lyrics: List<TimeSyncedLyric>,
    clockMs: State<Long>,
    activeIndex: Int,
    ink: Color,
    palette: DeepFeelPalette,
    glowPhases: DeepFeelGlowPhases?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val previous = activity?.requestedOrientation
        if (activity != null) {
            runSuspendCatching {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        onDispose {
            if (activity != null && previous != null) {
                runSuspendCatching { activity.requestedOrientation = previous }
            }
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val edgePx = with(density) { 8.dp.toPx() }
        val availablePx = (constraints.maxWidth - edgePx * 2).coerceAtLeast(1f)
        val reserveTranslation = remember(lyrics) { lyrics.any { it.translation.isNotBlank() } }
        val textMeasurer = rememberTextMeasurer()
        val wordGapPx = with(density) { 13.dp.toPx() }
        val wordStyle = EncoreTheme.typography.titleLarge.copy(
            fontSize = 34.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Bold,
        )
        // The stage keeps its shoulders: the line just sung above and the
        // line waiting below the lit one, both quiet, so the reader always
        // sees where the song came from and where it goes. The whole stack
        // climbs one step whenever the active line hands over — every slot's
        // newcomer rises in from below while its predecessor rises out
        // above, the same belt turning under every row.
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CoolNeighbourLine(
                index = activeIndex - 1,
                lyrics = lyrics,
                ink = ink,
                inkAlpha = 0.34f,
            )
            Spacer(modifier = Modifier.height(16.dp))
            AnimatedContent(
                targetState = activeIndex,
                transitionSpec = {
                    (
                        scaleIn(
                            initialScale = 0.86f,
                            animationSpec = tween(
                                durationMillis = 480,
                                delayMillis = 180,
                                easing = EncoreAnimation.DecelerateInterpolator
                            )
                        ) + fadeIn(
                            animationSpec = tween(
                                durationMillis = 240,
                                delayMillis = 180,
                                easing = EncoreAnimation.DecelerateInterpolator
                            )
                        )
                        ) togetherWith (
                        scaleOut(
                            targetScale = 1.16f,
                            animationSpec = tween(durationMillis = 480, easing = EncoreAnimation.DecelerateInterpolator)
                        ) + fadeOut(
                            animationSpec = tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator)
                        ) + slideOutVertically(
                            animationSpec = tween(durationMillis = 480, easing = EncoreAnimation.DecelerateInterpolator)
                        ) { full -> -full / 6 }
                        )
                },
                label = "coolLineCrossfade",
                modifier = Modifier.fillMaxWidth(),
            ) { index ->
                val line = lyrics.getOrNull(index)
                if (line == null) {
                    Box(modifier = Modifier)
                } else {
                    val revealWords = remember(line) {
                        if (line.isWordSynced) {
                            line.words.map { it.text to it.startMs }
                        } else {
                            listOf(line.text to line.startTimeMs)
                        }
                    }
                    val visibleCount by remember(line) {
                        derivedStateOf { revealWords.count { clockMs.value >= it.second } }
                    }
                    val naturalWidthPx = remember(line) {
                        val widths = revealWords.map { word ->
                            textMeasurer.measure(word.first, wordStyle).size.width
                        }
                        widths.sum() + wordGapPx * (widths.size - 1).coerceAtLeast(0)
                    }.toFloat()
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .deepFeelLineGlow(
                                    palette = palette,
                                    phases = glowPhases,
                                    progress = 1f
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(13.dp),
                                modifier = Modifier
                                    .animateContentSize(
                                        animationSpec = tween(
                                            durationMillis = 320,
                                            easing = EncoreAnimation.DecelerateInterpolator
                                        ),
                                        alignment = Alignment.Center
                                    )
                                    .lineFit(
                                        naturalWidthPx = naturalWidthPx,
                                        availablePx = availablePx
                                    ),
                            ) {
                                revealWords.take(visibleCount).forEach { (word, startMs) ->
                                    CoolWordReveal(
                                        text = word,
                                        startMs = startMs,
                                        clockMs = clockMs,
                                        ink = ink,
                                        style = wordStyle,
                                    )
                                }
                            }
                        }
                        if (reserveTranslation) {
                            CoolTranslationSlot(
                                translation = line.translation,
                                completeAtMs = line.words.lastOrNull()?.endMs ?: line.startTimeMs,
                                clockMs = clockMs,
                                ink = ink,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            CoolNeighbourLine(
                index = activeIndex + 1,
                lyrics = lyrics,
                ink = ink,
                inkAlpha = 0.22f,
            )
        }
    }
}

/**
 * A shoulder line of the stage — the one just sung or the one waiting —
 * quiet, small and single-line, riding the same belt as the lit line: when
 * the active hand moves on, the newcomer rises in from below and the old
 * row rises out above it. [index] keys the belt; the line it names is
 * looked up when the slot composes, so a handover animates between the two
 * lines rather than skipping between slots.
 */
@Composable
private fun CoolNeighbourLine(
    index: Int,
    lyrics: List<TimeSyncedLyric>,
    ink: Color,
    inkAlpha: Float,
) {
    AnimatedContent(
        targetState = index,
        transitionSpec = coolNeighbourShift(),
        label = "coolNeighbourCrossfade",
        modifier = Modifier.fillMaxWidth(),
    ) { slot ->
        val line = lyrics.getOrNull(slot)
        if (line == null) {
            Spacer(modifier = Modifier.height(26.dp))
        } else {
            Text(
                text = line.text,
                style = EncoreTheme.typography.bodyMedium.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = ink.copy(alpha = inkAlpha),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
            )
        }
    }
}

/** The belt's step for a shoulder slot: in from below once the handover
 *  lands, out above it — the same climb the lit line makes, gentler. The
 *  outgoing row reads exactly the way the lit line's handover does now: it
 *  fades while drifting up and growing past its resting size, so every slot
 *  of the stage — active, next and past — lifts away the same way instead
 *  of the shoulders shrinking inward. */
private fun coolNeighbourShift(): AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
    (
        fadeIn(
            tween(
                durationMillis = 300,
                delayMillis = 260,
                easing = EncoreAnimation.DecelerateInterpolator
            )
        ) + slideInVertically(
            tween(
                durationMillis = 300,
                delayMillis = 260,
                easing = EncoreAnimation.DecelerateInterpolator
            )
        ) { full -> full / 3 } + scaleIn(
            initialScale = 0.92f,
            animationSpec = tween(
                durationMillis = 300,
                delayMillis = 260,
                easing = EncoreAnimation.DecelerateInterpolator
            )
        )
        ) togetherWith (
        fadeOut(
            tween(
                durationMillis = 360,
                easing = EncoreAnimation.DecelerateInterpolator
            )
        ) + slideOutVertically(
            tween(
                durationMillis = 360,
                easing = EncoreAnimation.DecelerateInterpolator
            )
        ) { full -> -full / 5 } +
            // The lit line hands over at 1.16; the shoulders lift away a
            // touch gentler at 1.08, the same grow-past-resting instead
            // of the old shrink-to-0.92.
            scaleOut(
                targetScale = 1.08f,
                animationSpec = tween(
                    durationMillis = 360,
                    easing = EncoreAnimation.DecelerateInterpolator
                )
            )
        )
}

/**
 * Scales the word row so a full line shrinks onto the stage's usable
 * width, and reports the scaled size as the layout's own: the glow band,
 * the neighbours and the translation slot all reserve the height the drawn
 * type actually needs, and the row never outgrows the slot it was given.
 * The fit never magnifies the type past its natural measure, and a tall
 * stage caps it besides, so a short line keeps the size it was set in.
 */
private fun Modifier.lineFit(
    naturalWidthPx: Float,
    availablePx: Float,
): Modifier = Modifier.layout { measurable, incoming ->
    val placeable = measurable.measure(Constraints())
    val heightCap = if (incoming.maxHeight == Constraints.Infinity) {
        Float.MAX_VALUE
    } else {
        (incoming.maxHeight * 0.34f) / placeable.height.coerceAtLeast(1).toFloat()
    }
    val fit = (availablePx / naturalWidthPx.coerceAtLeast(1f)).coerceAtMost(1f).coerceAtMost(heightCap)
    val width = (placeable.width * fit).roundToInt()
    val height = (placeable.height * fit).roundToInt()
    layout(width, height) {
        placeable.placeRelativeWithLayer(0, 0) {
            scaleX = fit
            scaleY = fit
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

/**
 * One word of the lit line, revealed the moment the clock crosses it. The
 * word lands on a bouncy spring — the same physics the word-synced Scale
 * effect plays with — so it springs in past its resting size and settles,
 * instead of appearing flat on the beat.
 */
@Composable
private fun CoolWordReveal(
    text: String,
    startMs: Long,
    clockMs: State<Long>,
    ink: Color,
    style: TextStyle,
) {
    val revealed by remember(startMs) { derivedStateOf { clockMs.value >= startMs } }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(revealed) {
        progress.animateTo(
            targetValue = if (revealed) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
        )
    }
    Text(
        text = text,
        style = style.copy(color = ink),
        softWrap = false,
        maxLines = 1,
        overflow = TextOverflow.Visible,
        modifier = Modifier.graphicsLayer {
            val current = progress.value
            alpha = current
            translationY = (1f - current) * size.height * 0.20f
            // The spring's overshoot carries the scale past 1.0 for a beat
            // before it settles — the pegas the Scale effect plays with —
            // so the delta stays deep enough for the bounce to read.
            val scale = 0.78f + 0.22f * current
            scaleX = scale
            scaleY = scale
        },
    )
}

@Composable
private fun ColumnScope.CoolTranslationSlot(
    translation: String,
    completeAtMs: Long,
    clockMs: State<Long>,
    ink: Color,
) {
    val complete by remember(completeAtMs) {
        derivedStateOf { clockMs.value >= completeAtMs }
    }
    AnimatedVisibility(
        visible = complete && translation.isNotBlank(),
        modifier = Modifier.heightIn(min = 46.dp),
        enter = fadeIn(
            tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator)
        ) + slideInVertically(
            tween(durationMillis = 420, easing = EncoreAnimation.DecelerateInterpolator)
        ) { full -> full / 4 },
        exit = fadeOut(
            tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
        ) + slideOutVertically(
            tween(durationMillis = 240, easing = EncoreAnimation.DecelerateInterpolator)
        ) { full -> full / 4 },
    ) {
        Text(
            text = translation,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = ink.copy(alpha = 0.55f),
            ),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp),
        )
    }
}
