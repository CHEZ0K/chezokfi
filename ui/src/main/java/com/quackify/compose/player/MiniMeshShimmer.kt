package com.quackify.compose.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.sin

/**
 * The mesh gradient shimmer, in the small: the same four drifting colour
 * pools and diagonal light pass the tablet fullscreen backdrop runs, drawn
 * over the mini player's tint at a scale that suits a bar.
 *
 * The pools are fewer and tighter than the fullscreen mesh (a bar cannot
 * host four wide pools), the alphas sit lower so the tint still reads, and
 * the pass is slower — the mini player is a companion surface, and its
 * shimmer should whisper rather than announce.
 */
internal fun Modifier.miniMeshShimmer(
    palette: DeepFeelPalette,
    dominantColor: Color,
    clock: State<Float>?,
): Modifier = drawBehind {
    if (clock == null) return@drawBehind
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@drawBehind

    val t = clock.value
    val pools = meshPools(palette, dominantColor)
    val poolColors = pools.colors
    val bright = pools.luma > 0.66f

    // The same baked falloff the fullscreen pools read: the mask carries
    // the banding cure, the tint the colour, the draw alpha the bloom.
    val mask = meshPoolMask()
    for (i in poolColors.indices) {
        val phase = t * MINI_MESH_TAU + i * (MINI_MESH_TAU / 4f)
        val cx = w * (0.30f + 0.28f * sin(phase * 0.9f + i * 1.7f))
        val cy = h * (0.5f + 0.34f * sin(phase * 1.3f + i * 2.4f))
        val r = w * (0.30f + 0.08f * sin(phase * 0.7f + i))
        val poolAlpha = 0.12f + 0.06f * (0.5f + 0.5f * sin(phase * 1.1f))
        val side = (r * 2f).toInt().coerceAtLeast(1)
        drawImage(
            image = mask,
            dstOffset = IntOffset((cx - r).toInt(), (cy - r).toInt()),
            dstSize = IntSize(side, side),
            alpha = poolAlpha,
            colorFilter = ColorFilter.tint(poolColors[i])
        )
    }

    // The light pass: the same raised-cosine band, tinted dark over a
    // bright tint so it stays visible whatever the artwork.
    val sweepTint = if (bright) Color(0xFF0A0A0C) else Color.White
    val sweepAlpha = if (bright) 0.10f else 0.07f
    val sweepPhase = (t % 0.5f) / 0.5f
    val sweepCenterX = w * (-0.3f + 1.6f * sweepPhase)
    val sweepStops = meshSweepStops(sweepTint, sweepAlpha)
    drawRect(
        brush = Brush.linearGradient(
            *sweepStops,
            start = Offset(sweepCenterX - w * 0.35f, 0f),
            end = Offset(sweepCenterX + w * 0.35f, h)
        )
    )
}

/** One loop of the mini mesh, in the same units as the fullscreen clock. */
private const val MINI_MESH_TAU = 2f * Math.PI.toFloat()

/**
 * The mini mesh clock: 0..1 over 26 seconds, restarting forever. Slower
 * than the fullscreen wave (18s) because the surface it animates is a
 * companion, not the show. It rides the same capped wall-clock the
 * fullscreen backdrops do — the bar used to redraw at the display's full
 * frame rate, which a 120Hz panel turned into constant ambient work.
 */
@Composable
internal fun rememberMiniMeshClock(running: Boolean = true): State<Float> =
    rememberAmbientClock("miniMesh", MINI_MESH_LOOP_MS, running)

/** One full pass of the mini mesh loop, in milliseconds. */
private const val MINI_MESH_LOOP_MS = 26_000L
