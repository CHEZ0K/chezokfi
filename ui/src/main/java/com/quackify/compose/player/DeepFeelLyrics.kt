package com.quackify.compose.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

internal class DeepFeelPalette(
    val base: Color,
    val accent: Color,
    val glow: Color,
    val deepTop: Color,
    val deepBottom: Color
)

@Composable
internal fun rememberDeepFeelPalette(artworkColor: Color): DeepFeelPalette = remember(artworkColor) {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(artworkColor.toArgb(), hsv)
    hsv[1] = (hsv[1] * 1.4f).coerceIn(0.12f, 1f)
    hsv[2] = hsv[2].coerceIn(0.52f, 0.68f)
    val accent = Color(android.graphics.Color.HSVToColor(hsv))
    DeepFeelPalette(
        base = artworkColor,
        accent = accent,
        glow = lerp(accent, Color.White, 0.35f),
        deepTop = lerp(artworkColor, Color(0xFF0A0A10), 0.84f),
        deepBottom = lerp(artworkColor, Color(0xFF050507), 0.94f)
    )
}

internal class DeepFeelGlowPhases(
    val breathe: State<Float>,
    val sweep: State<Float>
)

/** One full out-and-back of the glow's breathe, in milliseconds. */
private const val GLOW_BREATHE_LOOP_MS = 2 * 8_600L

/** One full pass of the glow's sweep, in milliseconds. */
private const val GLOW_SWEEP_LOOP_MS = 6_400L

/**
 * The Reverse-mode breathing the old infinite transitions carried: a
 * sawtooth loop folded back on itself, half a loop each way — the same
 * 0→1→0 the Reverse repeat ran.
 */
private fun reverseWave(clock: Float): Float = 1f - kotlin.math.abs(2f * clock - 1f)

@Composable
internal fun rememberDeepFeelGlowPhases(): DeepFeelGlowPhases {
    // The same capped wall-clock the mesh shimmer rides: these phases used
    // to run at the display's full frame rate, uncapped — the one ambient
    // system the Personalization frame cap never reached — and a 120Hz
    // panel turned the lyrics reader into constant ambient work.
    val breatheLoop = rememberAmbientClock("deepFeelGlowBreathe", GLOW_BREATHE_LOOP_MS)
    val sweep = rememberAmbientClock("deepFeelGlowSweep", GLOW_SWEEP_LOOP_MS)
    return DeepFeelGlowPhases(
        breathe = remember(breatheLoop) { derivedStateOf { reverseWave(breatheLoop.value) } },
        sweep = sweep,
    )
}

private const val DEEP_FEEL_TAU = 6.2831855f

internal class DeepFeelBlob(
    val anchorX: Float,
    val anchorY: Float,
    val radius: Float,
    val stretchX: Float,
    val stretchY: Float,
    val tiltDeg: Float,
    val driftAmpX: Float,
    val driftAmpY: Float,
    val cyclesX: Int,
    val cyclesY: Int,
    val cyclesPulse: Int,
    val phaseX: Float,
    val phaseY: Float,
    val phasePulse: Float,
    val colorIndex: Int,
    val maxAlpha: Float
)

internal class DeepFeelFlowPhases(
    val clock: State<Float>,
    val breathe: State<Float>,
    val blobs: List<DeepFeelBlob>
)

/** One full pass of the flow's clock, in milliseconds. */
private const val FLOW_CLOCK_LOOP_MS = 30_000L

/** One full out-and-back of the flow's breathe, in milliseconds. */
private const val FLOW_BREATHE_LOOP_MS = 2 * 7_000L

@Composable
internal fun rememberDeepFeelFlowPhases(): DeepFeelFlowPhases {
    // On the capped wall-clock like every other ambient system — see
    // rememberDeepFeelGlowPhases.
    val clock = rememberAmbientClock("deepFeelFlowClock", FLOW_CLOCK_LOOP_MS)
    val breatheLoop = rememberAmbientClock("deepFeelFlowBreathe", FLOW_BREATHE_LOOP_MS)
    val breathe = remember(breatheLoop) { derivedStateOf { reverseWave(breatheLoop.value) } }
    val blobs = remember {
        val random = Random()
        List(7 + random.nextInt(4)) {
            DeepFeelBlob(
                anchorX = 0.08f + random.nextFloat() * 0.84f,
                anchorY = 0.02f + random.nextFloat() * 0.96f,
                radius = 0.26f + random.nextFloat() * 0.40f,
                stretchX = 1.1f + random.nextFloat() * 1.7f,
                stretchY = 0.55f + random.nextFloat() * 0.55f,
                tiltDeg = -38f + random.nextFloat() * 76f,
                driftAmpX = 0.05f + random.nextFloat() * 0.17f,
                driftAmpY = 0.03f + random.nextFloat() * 0.10f,
                cyclesX = 1 + random.nextInt(3),
                cyclesY = 1 + random.nextInt(3),
                cyclesPulse = 1 + random.nextInt(2),
                phaseX = random.nextFloat() * DEEP_FEEL_TAU,
                phaseY = random.nextFloat() * DEEP_FEEL_TAU,
                phasePulse = random.nextFloat() * DEEP_FEEL_TAU,
                colorIndex = random.nextInt(3),
                maxAlpha = 0.10f + random.nextFloat() * 0.12f
            )
        }
    }
    return DeepFeelFlowPhases(clock, breathe, blobs)
}

private val lineGlowPaint = Paint()

private class LineGlowWash(
    val palette: DeepFeelPalette,
    val pulse: Float,
    val core: Float,
    val brush: Brush
)

private var lineGlowWashCache: LineGlowWash? = null

private fun lineGlowWashBrush(palette: DeepFeelPalette, pulse: Float, core: Float): Brush {
    val cached = lineGlowWashCache
    if (cached != null && cached.palette === palette && cached.pulse == pulse && cached.core == core) {
        return cached.brush
    }
    val brush = Brush.horizontalGradient(
        0.0f to palette.accent.copy(alpha = 0f),
        0.06f to palette.accent.copy(alpha = 0.10f + 0.04f * pulse),
        (core * 0.5f) to palette.base.copy(alpha = 0.30f + 0.09f * pulse),
        core to palette.base.copy(alpha = 0.38f + 0.11f * pulse),
        (core + (1f - core) * 0.5f) to palette.base.copy(alpha = 0.30f + 0.09f * pulse),
        0.94f to palette.accent.copy(alpha = 0.10f + 0.04f * pulse),
        1.0f to palette.accent.copy(alpha = 0f)
    )
    lineGlowWashCache = LineGlowWash(palette, pulse, core, brush)
    return brush
}

private val lineGlowMaskBrushCache = HashMap<Long, Brush>()

private fun lineGlowMaskBrush(bandTop: Float, bandBottom: Float): Brush =
    lineGlowMaskBrushCache.getOrPut(
        (bandTop.toRawBits().toLong() shl 32) or bandBottom.toRawBits().toLong()
    ) {
        val bandHeight = bandBottom - bandTop
        // The top and bottom fades occupy this share of the band each; the
        // middle stays at full strength so the active line itself never dims.
        val fadeSpan = (bandHeight * 0.34f).coerceAtLeast(1f)
        val fadeFraction = (fadeSpan / bandHeight).coerceIn(0.02f, 0.49f)
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            (fadeFraction * 0.25f) to Color.White.copy(alpha = 0.16f),
            (fadeFraction * 0.5f) to Color.White.copy(alpha = 0.5f),
            (fadeFraction * 0.75f) to Color.White.copy(alpha = 0.84f),
            fadeFraction to Color.White,
            (1f - fadeFraction) to Color.White,
            (1f - fadeFraction * 0.75f) to Color.White.copy(alpha = 0.84f),
            (1f - fadeFraction * 0.5f) to Color.White.copy(alpha = 0.5f),
            (1f - fadeFraction * 0.25f) to Color.White.copy(alpha = 0.16f),
            1.0f to Color.Transparent,
            startY = bandTop,
            endY = bandBottom
        )
    }

internal fun Modifier.deepFeelLineGlow(
    palette: DeepFeelPalette,
    phases: DeepFeelGlowPhases?,
    progress: Float
): Modifier {
    if (phases == null) return this
    return drawBehind {
        if (progress <= 0.01f) return@drawBehind
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@drawBehind
        val breathe = phases.breathe.value
        val sweep = phases.sweep.value
        val pulse = sin(breathe * PI.toFloat())
        // The wash bleeds past the text block so the highlight reads as a
        // band of light rather than a box behind words: a cushion of air
        // above and below, and vertical ramps that dissolve the band into
        // the backdrop instead of cutting it off.
        val pad = 6.dp.toPx()
        val bandTop = -pad
        val bandBottom = h + pad
        val bandHeight = bandBottom - bandTop
        val core = (0.5f + 0.07f * sin(DEEP_FEEL_TAU * sweep)).coerceIn(0.08f, 0.92f)
        // Painted as ONE rect, then faded at the edges by masking the same
        // layer with a vertical alpha ramp. The band was once sliced into
        // stacked rects and the seams between slices — each painted twice
        // where they overlapped — showed up as faint white hairlines
        // cutting the highlight into little boxes; one surface, one mask,
        // and the band is seamless.
        val wash = lineGlowWashBrush(palette, pulse, core)
        val bandRect = Rect(0f, bandTop, w, bandBottom)
        // The vertical fade as a piecewise-linear smoothstep: full strength
        // through the middle, easing out over the fade span at both edges —
        // the same eased shape the sliced version had, minus the seams.
        val maskBrush = lineGlowMaskBrush(bandTop, bandBottom)
        drawIntoCanvas { canvas ->
            canvas.saveLayer(bandRect, lineGlowPaint)
            drawRect(
                brush = wash,
                topLeft = Offset(0f, bandTop),
                size = Size(w, bandHeight),
                alpha = progress
            )
            // DstIn multiplies the layer's alpha by the mask, dissolving
            // the band's top and bottom edges into the backdrop in one
            // continuous surface.
            drawRect(
                brush = maskBrush,
                topLeft = Offset(0f, bandTop),
                size = Size(w, bandHeight),
                blendMode = BlendMode.DstIn
            )
            canvas.restore()
        }
    }
}

internal fun Modifier.deepFeelBackdrop(
    topColor: Color,
    bottomColor: Color,
    palette: DeepFeelPalette,
    phases: DeepFeelFlowPhases?,
    flowReveal: Float
): Modifier = drawWithCache {
    // The base wash changes only when its colours do; the blobs change
    // every tick — cache the one, draw the other.
    val base = Brush.verticalGradient(
        0.0f to topColor,
        1.0f to bottomColor
    )
    onDrawBehind { drawRect(brush = base) }
}.drawBehind {
    if (phases == null || flowReveal <= 0.01f) return@drawBehind
    val w = size.width
    val h = size.height
    val clock = phases.clock.value
    for (blob in phases.blobs) {
        val center = Offset(
            blob.anchorX * w + blob.driftAmpX * w * sin(DEEP_FEEL_TAU * clock * blob.cyclesX + blob.phaseX),
            blob.anchorY * h + blob.driftAmpY * h * sin(DEEP_FEEL_TAU * clock * blob.cyclesY + blob.phaseY)
        )
        val pulse = 0.72f + 0.28f * sin(DEEP_FEEL_TAU * clock * blob.cyclesPulse + blob.phasePulse)
        val radius = blob.radius * w * (0.92f + 0.08f * pulse)
        val color = when (blob.colorIndex) {
            0 -> palette.base
            1 -> palette.accent
            else -> palette.glow
        }
        // The blob was a radial gradient brush rebuilt for every blob on
        // every tick — the same trap the mesh pools fell into. The baked
        // mask carries the same eased falloff, the tint the colour and the
        // draw alpha the bloom: one scaled image per blob, nothing rebuilt
        // per tick.
        val side = (radius * 2f).toInt().coerceAtLeast(1)
        withTransform({
            rotate(degrees = blob.tiltDeg, pivot = center)
            scale(scaleX = blob.stretchX, scaleY = blob.stretchY, pivot = center)
        }) {
            drawImage(
                image = DeepFeelMasks.blob,
                dstOffset = IntOffset((center.x - radius).toInt(), (center.y - radius).toInt()),
                dstSize = IntSize(side, side),
                alpha = blob.maxAlpha * pulse * flowReveal,
                colorFilter = ColorFilter.tint(color),
            )
        }
    }
    val breath = sin(phases.breathe.value * PI.toFloat())
    val washRadius = w * (0.60f + 0.16f * breath)
    drawImage(
        image = DeepFeelMasks.radial,
        dstOffset = IntOffset(
            (w * 0.5f - washRadius).toInt(),
            (h * 1.10f - washRadius).toInt()
        ),
        dstSize = IntSize((washRadius * 2f).toInt(), (washRadius * 2f).toInt()),
        alpha = (0.12f + 0.08f * breath) * flowReveal,
        colorFilter = ColorFilter.tint(palette.accent),
    )
}
/**
 * The tablet wave shore, as Vertical Edge Anchored Layered Sine Waves with
 * Gradient Opacity.
 *
 * Each layer is one sheet anchored to the *right edge* of the screen: its
 * crest runs vertically (top to bottom), and the sheet fills leftward from
 * that crest. Layer widths vary — random but orderly, fixed once per layer —
 * so the shoreline reads as several overlapping sheets rather than one.
 *
 * Performance: the blurred sheet for each layer is baked into a Bitmap
 * exactly once (per size change), because blur is by far the most expensive
 * step and it never changes shape. Per frame the layers only translate
 * vertically at different speeds, scale gently through their width and
 * height breathe, and breathe in alpha, which is a cheap texture draw. No
 * allocations happen in the draw path.
 */
internal class TabletWaveSheet(
    /** The baked, pre-blurred sheet variants: Bitmaps of sheetW x sheetH.
     *  Several are baked per layer so the crest itself can morph — each
     *  variant bends the sine differently, and the draw cross-fades around
     *  the ring continuously, which reads as the wave reshaping itself. */
    val variants: List<android.graphics.Bitmap>,
    /** Fraction of screen width the sheet covers from the right edge. */
    val widthFraction: Float,
    /** Vertical travel per wave loop; sign gives the roll direction. */
    val driftPerLoop: Float,
    /** How fast the crest morphs around its variant ring, loops per wave loop. */
    val morphPerLoop: Float,
    /** Peak alpha of the gradient opacity, breathed over time. */
    val maxAlpha: Float,
    /** Phase offset so the layers never breathe in unison. */
    val breathePhase: Float,
    /** A second, independent phase for the quicker wobble harmonics, so the
     *  organic size motion of one layer never shadows another's. */
    val wobblePhase: Float,
)

/** Phases for the tablet wave shore: the clock plus the baked sheets. */
internal class TabletWavePhases(
    val clock: State<Float>,
    val sheets: List<TabletWaveSheet>
)

/**
 * Builds and bakes the wave sheets once per palette + size. The randomness
 * (sheet widths, speeds, anchors) is drawn from a fixed seed so it is
 * "random but orderly": every layer differs, but the same every frame.
 */
/** One full pass of the backdrop loop, in milliseconds. */
private const val WAVE_LOOP_MS = 18_000L

/**
 * The gap between two ambient clock ticks, from the Personalization frame
 * cap: the backdrops are slow, blurred ambient motion, so a tick rate well
 * under the display's reads the same at a far lower sustained GPU load,
 * which is what the cap is for. Zero means uncapped — follow the display.
 */
private fun ambientFrameNs(): Long {
    val cap = AmbientOptions.fpsCap
    if (cap <= 0) return 0L
    return 1_000_000_000L / cap
}

/**
 * How long a freshly composed surface stays still before its backdrop clock
 * starts ticking: the player's entrance animation runs unopposed by the
 * ambient raster work, which is what made opening it feel laggy.
 */
private const val BACKDROP_WAKE_MS = 350L

/**
 * Draw-time sheet height as a multiple of the view height. The sheets
 * must always overtop the screen so the vertical roll can wrap with the
 * seam off-screen; 1.9x leaves room for the height breathe on top.
 */
private const val WAVE_SHEET_HEIGHT_FACTOR = 1.9f

/**
 * Caps on the *baked* sheet size. The draw scales freely (the waves are
 * heavily blurred, so an upscaled bake reads the same), but the bitmaps
 * are kept bounded so a large tablet does not bake nine poster-sized
 * ARGB sheets.
 */
private const val WAVE_BAKE_WIDTH_CAP_PX = 1152
private const val WAVE_BAKE_HEIGHT_CAP_PX = 2304

/**
 * How far the width and height breathe swell and settle. Each axis rides two
 * harmonics of the loop clock — a main swell and a quicker wobble — so the
 * amplitude and the wavelength change independently and never quite repeat
 * within a loop, while every harmonic still runs whole cycles so the size
 * returns to its loop-start value exactly when the clock restarts and the
 * seam never shows a jump.
 */
private const val WAVE_WIDTH_BREATHE = 0.22f
private const val WAVE_HEIGHT_BREATHE = 0.16f

/**
 * The amplitude swell rides two cycles and five cycles of the loop clock
 * (9 s and 3.6 s), the wavelength stretch three and seven (6 s and 2.6 s):
 * fast enough to read as the wave itself breathing, slow enough to stay
 * calm, and mutually out of step so the two axes never sync up.
 */
private const val WAVE_AMPLITUDE_SWELL_CYCLES = 2f
private const val WAVE_AMPLITUDE_WOBBLE_CYCLES = 5f
private const val WAVE_WAVELENGTH_SWELL_CYCLES = 3f
private const val WAVE_WAVELENGTH_WOBBLE_CYCLES = 7f

/** How much of each axis's breathe comes from its main swell vs its wobble. */
private const val WAVE_BREATHE_SWELL_SHARE = 0.70f

/**
 * The baked crest stands 7% shorter than it did: the shore reads a touch
 * lower-key against the artwork wash without losing its presence.
 */
private const val WAVE_CREST_HEIGHT = 0.93f

/**
 * The 0..1 loop fraction every backdrop motion reads: 0..1, restarting
 * forever. Whole-cycle rhythms keep the restart invisible.
 *
 * The fraction advances at most once per cap gap — the loop is wall-clock
 * driven, so a skipped tick never offsets the rhythm, and a cap changed
 * mid-flight is picked up on the very next tick without a restart.
 */
@Composable
internal fun rememberAmbientClock(
    label: String,
    loopMs: Long,
    running: Boolean = true,
): State<Float> {
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(label, running) {
        if (!running) return@LaunchedEffect
        delay(BACKDROP_WAKE_MS)
        var lastTick = -1L
        while (true) {
            val frameNs = ambientFrameNs()
            withFrameNanos { now ->
                if (lastTick < 0L) {
                    lastTick = now
                } else if (frameNs <= 0L || now - lastTick >= frameNs) {
                    val stepMs = ((now - lastTick) / 1_000_000f).coerceIn(0f, 100f)
                    lastTick = now
                    clock.value = (clock.value + stepMs / loopMs) % 1f
                }
            }
        }
    }
    return clock
}

@Composable
internal fun rememberNpvBackdropClock(
    label: String,
    running: Boolean = true,
): State<Float> =
    rememberAmbientClock(label, WAVE_LOOP_MS, running)

@Composable
internal fun rememberTabletWavePhases(
    palette: DeepFeelPalette,
    viewWidthPx: Int,
    viewHeightPx: Int,
): TabletWavePhases? {
    // The whole shore is a function of this one loop fraction — the roll,
    // the morph and the breathe all read it, so they stay locked together
    // and the loop seam never shows.
    val clock = rememberNpvBackdropClock("tabletWave")
    var sheets by remember { mutableStateOf<List<TabletWaveSheet>?>(null) }
    // Baking blurs nine large bitmaps; on the composition thread it owned
    // the entrance's first frames, so it runs behind the frame and the
    // shore fades in over the base wash once it lands.
    LaunchedEffect(palette, viewWidthPx, viewHeightPx) {
        if (viewWidthPx <= 0 || viewHeightPx <= 0) {
            sheets = null
        } else {
            sheets = withContext(Dispatchers.Default) {
                bakeWaveSheets(palette, viewWidthPx, viewHeightPx)
            }
        }
    }
    return sheets?.let { TabletWavePhases(clock, it) }
}

private suspend fun bakeWaveSheets(
    palette: DeepFeelPalette,
    viewWidthPx: Int,
    viewHeightPx: Int,
): List<TabletWaveSheet> {
    val random = Random(20261128)
    val colors = listOf(palette.base, palette.accent, palette.glow)
    return colors.mapIndexed { index, color ->
        currentCoroutineContext().ensureActive()
        // Wider sheets than before: the shore now claims up to ~
        // two-thirds of the screen width on its front layer, where it
        // used to top out around half.
        val widthFraction = (0.5f + random.nextFloat() * 0.14f) *
            (1f - index * 0.12f).coerceAtLeast(0.62f)
        val sheetW = (viewWidthPx * widthFraction)
            .toInt().coerceIn(8, WAVE_BAKE_WIDTH_CAP_PX)
        val sheetH = (viewHeightPx * WAVE_SHEET_HEIGHT_FACTOR)
            .toInt().coerceIn(8, WAVE_BAKE_HEIGHT_CAP_PX)
        val maxAlpha = 0.22f + index * 0.10f
        // Three baked variants per layer: same fill and rhythm, the
        // crest bent differently in each, for the morph cross-fade.
        // The blur is heavy — a strong ambient haze rather than a thin
        // softening edge — so the shore reads as atmosphere, not lines.
        val variants = (0 until WAVE_VARIANTS).map { v ->
            currentCoroutineContext().ensureActive()
            bakeWaveSheet(
                color = color,
                sheetW = sheetW,
                sheetH = sheetH,
                blurPx = (64f + index * 16f),
                maxAlpha = maxAlpha,
                seed = random.nextLong(),
            )
        }
        TabletWaveSheet(
            variants = variants,
            widthFraction = widthFraction,
            // Whole sheets of travel per loop — anything fractional
            // leaves the roll mid-travel when the clock restarts, which
            // reads as the shore snapping back to its start.
            driftPerLoop = (1f + random.nextInt(2)) *
                (if (index % 2 == 0) 1f else -1f),
            // Exactly one pass around the variant ring per loop, so the
            // crossfade ends on the pair it began with at the seam.
            morphPerLoop = WAVE_VARIANTS.toFloat(),
            maxAlpha = maxAlpha,
            breathePhase = random.nextFloat() * DEEP_FEEL_TAU,
            wobblePhase = random.nextFloat() * DEEP_FEEL_TAU,
        )
    }
}

/** Baked crest shapes per layer; more is a smoother morph, costlier a bake. */
private const val WAVE_VARIANTS = 3

/**
 * Bakes one wave sheet: a sine crest running vertically down the bitmap,
 * filled leftward to the sheet's own left edge, with a horizontal gradient
 * that fades the fill toward that edge (Gradient Opacity), then blurred
 * once. The crest is random-but-orderly: two sines whose amplitudes come
 * from the fixed seed, sampled every 6px.
 */
private fun bakeWaveSheet(
    color: Color,
    sheetW: Int,
    sheetH: Int,
    blurPx: Float,
    maxAlpha: Float,
    seed: Long,
): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(sheetW, sheetH,
        android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val random = Random(seed)
    // Whole crests per tile: the baked sheet is stacked in copies, and the
    // crest has to land on itself at the tile border or every seam the
    // roll brings on screen shows a break in the wave. Both frequencies
    // are integers for the same reason.
    val cycles = 2 + random.nextInt(2)
    val chopsPerCycle = 4 + random.nextInt(2)
    // The crest stands WAVE_CREST_HEIGHT of its former height: the whole
    // visible wave - the main bulge and the chop riding it - scales together,
    // so the silhouette stays the same shape, just closer to the edge.
    val mainAmp = sheetW * (0.22f + random.nextFloat() * 0.12f) * WAVE_CREST_HEIGHT
    val chopAmp = sheetW * (0.055f + random.nextFloat() * 0.045f) * WAVE_CREST_HEIGHT
    val wavelength = sheetH / cycles.toFloat()
    val phase = random.nextFloat() * 2f * PI.toFloat()
    val argb = color.copy(alpha = maxAlpha).toArgb()

    val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(
            sheetW.toFloat(), 0f,
            0f, 0f,
            argb,
            color.copy(alpha = 0f).toArgb(),
            android.graphics.Shader.TileMode.CLAMP
        )
    }
    val path = android.graphics.Path().apply {
        var y = 0f
        moveTo(0f, 0f)
        while (y <= sheetH) {
            val crestX = sheetW - mainAmp -
                mainAmp * 0.72f * sin(y / wavelength * 2f * PI.toFloat() + phase) -
                chopAmp * sin(y / wavelength * chopsPerCycle * 2f * PI.toFloat() + phase * 2f)
            lineTo(crestX.coerceIn(0f, sheetW.toFloat()), y)
            y += 6f
        }
        lineTo(sheetW.toFloat(), sheetH.toFloat())
        lineTo(sheetW.toFloat(), 0f)
        close()
    }
    // The blur happens here, once, at bake time — never in the draw path.
    fill.maskFilter = android.graphics.BlurMaskFilter(
        blurPx, android.graphics.BlurMaskFilter.Blur.NORMAL)
    canvas.drawPath(path, fill)
    return bitmap
}

/**
 * The baked alpha masks and shared stop ladders every mesh shimmer reads.
 *
 * The pool falloff and the sweep band were rebuilt as stop ladders on every
 * tick — around sixty boxed pairs per frame per surface — while each pool
 * was a full-screen shader gradient. The pools are now one baked 256-step
 * mask, tinted and placed per tick, and the sweep ladder is built once per
 * tint variant; the baked falloff also reads smoother than the 12-stop
 * ladder it replaces, since every quantisation step sits under one level
 * of alpha.
 */
private object MeshShimmerMasks {
    const val POOL_SIDE = 256

    /** The radial pool falloff, white carrying the eased alpha shape. */
    val pool: ImageBitmap by lazy { bakePoolMask() }

    private fun bakePoolMask(): ImageBitmap {
        val side = POOL_SIDE
        val half = side / 2f
        val pixels = IntArray(side * side)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val u = (kotlin.math.hypot((x - half).toDouble(), (y - half).toDouble()) / half).toFloat()
                val a = when {
                    u >= 1f -> 0f
                    u <= 0.62f -> 1f - 0.45f * (u / 0.62f)
                    else -> 0.55f * (1f - (u - 0.62f) / 0.38f)
                }
                pixels[y * side + x] =
                    (a.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255).shl(24) or 0x00FFFFFF
            }
        }
        val bitmap = android.graphics.Bitmap.createBitmap(
            side, side, android.graphics.Bitmap.Config.ARGB_8888
        )
        bitmap.setPixels(pixels, 0, side, 0, 0, side, side)
        return bitmap.asImageBitmap()
    }
}

internal fun meshPoolMask(): ImageBitmap = MeshShimmerMasks.pool

private val meshSweepStopCache = HashMap<Int, Array<Pair<Float, Color>>>()

internal fun meshSweepStops(tint: Color, peak: Float): Array<Pair<Float, Color>> =
    meshSweepStopCache.getOrPut(tint.copy(alpha = peak).toArgb()) {
        val steps = 16
        Array(steps + 1) { step ->
            val t = step.toFloat() / steps
            val a = peak * (0.5f - 0.5f * kotlin.math.cos(2f * Math.PI.toFloat() * t))
            t to tint.copy(alpha = a.coerceIn(0f, peak))
        }
    }

internal class MeshPools(
    val palette: DeepFeelPalette,
    val dominantColor: Color,
    val colors: Array<Color>,
    val luma: Float
)

private var meshPoolsCache: MeshPools? = null

internal fun meshPools(palette: DeepFeelPalette, dominantColor: Color): MeshPools {
    val cached = meshPoolsCache
    if (cached != null && cached.palette === palette && cached.dominantColor == dominantColor) {
        return cached
    }
    val colors = arrayOf(palette.base, palette.accent, palette.glow, dominantColor)
    var lumaSum = 0.0
    for (color in colors) {
        lumaSum += (0.299f * color.red + 0.587f * color.green + 0.114f * color.blue).toDouble()
    }
    val pools = MeshPools(palette, dominantColor, colors, (lumaSum / colors.size).toFloat())
    meshPoolsCache = pools
    return pools
}

/**
 * The baked radial falloffs the deep feel blobs and their breathing wash
 * read: the blob's eased centre-heavy falloff and the plain linear one.
 * Both were stop-ladder gradient brushes rebuilt for every blob on every
 * tick — the same trap the mesh pools fell into — and are baked masks now,
 * tinted and placed per tick exactly the way the pools are.
 */
private object DeepFeelMasks {
    const val SIDE = 256

    /** The blob's own falloff: full at the centre, half at 42%, gone at the rim. */
    val blob: ImageBitmap by lazy {
        bake { u ->
            when {
                u <= 0.42f -> 1f - 0.5f * (u / 0.42f)
                else -> 0.5f * (1f - (u - 0.42f) / 0.58f)
            }
        }
    }

    /** The plain linear falloff: full at the centre, gone at the rim. */
    val radial: ImageBitmap by lazy { bake { u -> 1f - u } }

    private fun bake(falloff: (Float) -> Float): ImageBitmap {
        val side = SIDE
        val half = side / 2f
        val pixels = IntArray(side * side)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val u = (kotlin.math.hypot((x - half).toDouble(), (y - half).toDouble()) / half).toFloat()
                val a = falloff(u).coerceIn(0f, 1f)
                pixels[y * side + x] = (a * 255f).toInt().coerceIn(0, 255).shl(24) or 0x00FFFFFF
            }
        }
        val bitmap = android.graphics.Bitmap.createBitmap(
            side, side, android.graphics.Bitmap.Config.ARGB_8888
        )
        bitmap.setPixels(pixels, 0, side, 0, 0, side, side)
        return bitmap.asImageBitmap()
    }
}

/**
 * The mesh gradient shimmer shared by every fullscreen backdrop: four
 * soft colour pools from the artwork palette drifting on lissajous paths,
 * their overlaps reading as one blended mesh, and a slow band of light
 * sweeping across the whole backdrop like light catching the fabric of
 * the mesh. [sweepTopToBottom] runs the band downward instead of the
 * tablet's diagonal crosswise pass.
 */
private fun DrawScope.drawNpvMeshShimmer(
    dominantColor: Color,
    palette: DeepFeelPalette,
    clock: Float,
    sweepTopToBottom: Boolean,
) {
    val w = size.width
    val h = size.height
    val pools = meshPools(palette, dominantColor)
    val poolColors = pools.colors
    // How light the backdrop already is: the pools and the white sweep
    // vanish into a near-white palette, so the sweep carries a shadow
    // tint there instead — darker than what it crosses, so the pass
    // always reads against both dark and light palettes alike.
    val brightBackdrop = pools.luma > 0.66f
    val sweepTint = if (brightBackdrop) Color(0xFF0A0A0C) else Color.White
    val sweepAlpha = if (brightBackdrop) 0.14f else 0.10f
    val mask = meshPoolMask()
    for (i in poolColors.indices) {
        // Every drift term is a whole multiple of the clock's turn, so
        // the pools return to their loop-start pose when it restarts.
        val phase = clock * DEEP_FEEL_TAU + i * (DEEP_FEEL_TAU / 4f)
        val cx = w * (0.28f + 0.30f * sin(phase + i * 1.7f))
        val cy = h * (0.26f + 0.32f * sin(phase * 2f + i * 2.4f))
        val r = w * (0.42f + 0.12f * sin(phase + i))
        // Each pool blooms to a third alpha and holds most of it deep
        // into the radius: the overlaps carry real colour now, so the
        // mesh reads as a moving wash instead of a hint. The baked mask
        // carries the eased falloff (the 8-bit banding cure), the tint
        // the colour, and the draw alpha the bloom — one scaled image
        // per pool, nothing rebuilt per tick.
        val poolAlpha = 0.20f + 0.10f * (0.5f + 0.5f * sin(phase))
        val side = (r * 2f).toInt().coerceAtLeast(1)
        drawImage(
            image = mask,
            dstOffset = IntOffset((cx - r).toInt(), (cy - r).toInt()),
            dstSize = IntSize(side, side),
            alpha = poolAlpha,
            colorFilter = ColorFilter.tint(poolColors[i])
        )
    }
    // The shimmer sweep: a band of light crossing the mesh, one pass per
    // two loops. It should be the first thing the eye catches. Over a
    // light palette the band flips to a shadow pass: same geometry, dark
    // tint, so the shimmer stays visible against near-white art.
    val sweepPhase = (clock % 0.5f) / 0.5f
    val sweepStops = meshSweepStops(sweepTint, sweepAlpha)
    if (sweepTopToBottom) {
        val sweepCenterY = h * (-0.3f + 1.6f * sweepPhase)
        // The band's stops run alpha-zero at both ends, so everything
        // outside the band is invisible: only the band itself is filled
        // now instead of the whole backdrop.
        val bandTop = (sweepCenterY - h * 0.35f).coerceIn(0f, h)
        val bandBottom = (sweepCenterY + h * 0.35f).coerceIn(0f, h)
        if (bandBottom > bandTop) {
            clipRect(left = 0f, top = bandTop, right = w, bottom = bandBottom) {
                drawRect(
                    brush = Brush.linearGradient(
                        *sweepStops,
                        start = Offset(0f, sweepCenterY - h * 0.35f),
                        end = Offset(0f, sweepCenterY + h * 0.35f)
                    )
                )
            }
        }
    } else {
        val sweepCenterX = w * (-0.3f + 1.6f * sweepPhase)
        drawRect(
            brush = Brush.linearGradient(
                *sweepStops,
                start = Offset(sweepCenterX - w * 0.35f, 0f),
                end = Offset(sweepCenterX + w * 0.35f, h)
            )
        )
    }
}

/**
 * The phone fullscreen backdrop: the same mesh gradient shimmer the
 * tablet shore carries — pools and a downward sweep — laid over the
 * caller's own base wash. Video and the docked dual pane keep their
 * flat colour; only the expanded phone player breathes.
 */
internal fun Modifier.npvMeshShimmerBackdrop(
    dominantColor: Color,
    palette: DeepFeelPalette,
    clock: State<Float>?,
): Modifier = drawBehind {
    if (clock == null || size.width <= 0f || size.height <= 0f) return@drawBehind
    drawNpvMeshShimmer(
        dominantColor = dominantColor,
        palette = palette,
        clock = clock.value,
        sweepTopToBottom = true,
    )
}

/**
 * The tablet fullscreen backdrop: the artwork colour washes left to right
 * as before, and the right edge hosts the anchored wave sheets. Each sheet
 * slides vertically (top to bottom or the reverse), sways, breathes in
 * alpha, and swells and settles in width (its crest's amplitude) and height
 * (its wavelength) on independent multi-harmonic rhythms, so the wave keeps
 * changing size and shape the way open water does; because the sheets are
 * pre-baked, per-frame work is three scaled image draws.
 */
internal fun Modifier.tabletWaveBackdrop(
    dominantColor: Color,
    palette: DeepFeelPalette,
    phases: TabletWavePhases?
): Modifier = drawWithCache {
    // The base wash changes only when the dominant colour does; the sheets
    // change every tick — cache the one, draw the other.
    val base = Brush.horizontalGradient(
        0.0f to dominantColor,
        0.42f to lerp(dominantColor, Color(0xFF101012), 0.30f),
        0.75f to lerp(dominantColor, Color(0xFF0B0B0D), 0.62f),
        1.0f to Color(0xFF08080A)
    )
    onDrawBehind { drawRect(brush = base) }
}.drawBehind {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@drawBehind

    if (phases != null) {
        drawNpvMeshShimmer(
            dominantColor = dominantColor,
            palette = palette,
            clock = phases.clock.value,
            sweepTopToBottom = false,
        )
    }
    if (phases == null) return@drawBehind

    val clock = phases.clock.value
    for (sheet in phases.sheets) {
        // The size breathe, remade as living water: the width (which is the
        // crest's amplitude - how far the wave reaches across the screen) and
        // the height (which is its wavelength - how far apart the crests sit)
        // each swell on their own rhythm, and each rhythm is two harmonics of
        // the loop clock blended together - a main swell with a quicker
        // wobble riding it - so the amplitude and the wavelength change
        // smoothly but never in step, never quite the same way twice inside
        // a loop. Every harmonic runs whole cycles, so at the loop seam the
        // size is exactly where it started and the wrap stays invisible. The
        // right edge stays anchored: a wider sheet reaches further across
        // the screen, it does not drift off the edge.
        val turn = clock * DEEP_FEEL_TAU
        val amplitudeSwell = 0.5f + 0.5f * sin(turn * WAVE_AMPLITUDE_SWELL_CYCLES + sheet.breathePhase)
        val amplitudeWobble = 0.5f + 0.5f * sin(turn * WAVE_AMPLITUDE_WOBBLE_CYCLES + sheet.wobblePhase)
        val wavelengthSwell = 0.5f + 0.5f * sin(turn * WAVE_WAVELENGTH_SWELL_CYCLES + sheet.breathePhase + PI.toFloat())
        val wavelengthWobble = 0.5f + 0.5f * sin(turn * WAVE_WAVELENGTH_WOBBLE_CYCLES + sheet.wobblePhase * 1.7f)
        val widthBreathe = 1f + WAVE_WIDTH_BREATHE * (
            WAVE_BREATHE_SWELL_SHARE * amplitudeSwell +
                (1f - WAVE_BREATHE_SWELL_SHARE) * amplitudeWobble
            )
        val heightBreathe = 1f + WAVE_HEIGHT_BREATHE * (
            WAVE_BREATHE_SWELL_SHARE * wavelengthSwell +
                (1f - WAVE_BREATHE_SWELL_SHARE) * wavelengthWobble
            )
        val sheetW = w * sheet.widthFraction * widthBreathe
        val sheetH = h * WAVE_SHEET_HEIGHT_FACTOR * heightBreathe

        // The roll: the whole sheet travels top to bottom (or the reverse),
        // wrapping seamlessly — the sheet overtops the screen and each copy
        // is drawn twice, one full sheet apart, so the seam stays off-screen.
        val travel = (clock * sheet.driftPerLoop) % 1f
        val wrapped = if (travel < 0f) travel + 1f else travel
        val top = -sheetH * wrapped

        // The morph: the crest cross-fades around its baked variant ring.
        // Position (which pair) and blend (how far between them) both come
        // off the same clock, so the loop restarts mid-blend on the pair
        // that ends where the first began — seamless with the wave loop.
        val morphPos = clock * sheet.morphPerLoop
        val ringIdx = morphPos.toInt() % sheet.variants.size
        val nextIdx = (ringIdx + 1) % sheet.variants.size
        val blend = morphPos - morphPos.toInt()

        // The sway: a slow side-to-side lean, so the shore breathes
        // horizontally as well as rolling vertically.
        val sway = sin(clock * DEEP_FEEL_TAU + sheet.breathePhase) * 10.dp.toPx()
        val left = (w - sheetW).toInt() + sway.toInt()

        // The breathe: each layer's gradient opacity swells and settles out
        // of phase with its neighbours.
        val breathe = 0.62f + 0.38f *
            (0.5f + 0.5f * sin(clock * DEEP_FEEL_TAU + sheet.breathePhase))
        val alpha = (sheet.maxAlpha * breathe).coerceIn(0f, 1f)

        // Both variants drawn in the same pass, blended by alpha: the
        // outgoing fades as the incoming swells, and the sum stays capped
        // because each variant already carries the layer's gradient fill.
        val from = sheet.variants[ringIdx].asImageBitmap()
        val to = sheet.variants[nextIdx].asImageBitmap()
        val fromAlpha = alpha * (1f - blend)
        val toAlpha = alpha * blend
        // Draw twice for the wrap: the seam between copies falls off-screen.
        for (copy in 0..1) {
            val copyTop = top + copy * sheetH
            if (fromAlpha > 0.01f) {
                drawImage(
                    image = from,
                    dstOffset = IntOffset(left, copyTop.toInt()),
                    dstSize = IntSize(sheetW.toInt(), sheetH.toInt()),
                    alpha = fromAlpha
                )
            }
            if (toAlpha > 0.01f) {
                drawImage(
                    image = to,
                    dstOffset = IntOffset(left, copyTop.toInt()),
                    dstSize = IntSize(sheetW.toInt(), sheetH.toInt()),
                    alpha = toAlpha
                )
            }
        }
    }

    // The light bloom: a soft glow that breathes against the right edge,
    // like the waves catching the artwork's light. A baked linear falloff,
    // tinted and placed — the radial brush was rebuilt every tick.
    val bloomPhase = sin(clock * DEEP_FEEL_TAU * 0.5f)
    val bloomRadius = w * 0.22f
    drawImage(
        image = DeepFeelMasks.radial,
        dstOffset = IntOffset(
            (w * 0.94f - bloomRadius).toInt(),
            (h * (0.42f + 0.06f * bloomPhase) - bloomRadius).toInt()
        ),
        dstSize = IntSize((bloomRadius * 2f).toInt(), (bloomRadius * 2f).toInt()),
        alpha = 0.16f + 0.08f * (0.5f + 0.5f * bloomPhase),
        colorFilter = ColorFilter.tint(palette.glow),
    )
}

