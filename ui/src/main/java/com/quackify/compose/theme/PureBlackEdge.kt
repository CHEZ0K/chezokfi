package com.quackify.compose.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Pure Black Mode turns every card surface (#282828) the same black as the
 * background behind it, and a flat black-on-black card can vanish — its
 * corners, its very card-ness, unreadable. The fix is the classic AMOLED
 * one: while the mode holds, each surface wears a hairline stroke one
 * shade off the black, so the edge reads without lifting the surface off
 * the all-off pixels the mode exists for.
 *
 * The mini player is the one card that stays bare: its tinted bar carries
 * the artwork's colour (and the mesh shimmer's pools), so it never
 * collapses into the background and keeps its clean edge.
 */
private val PureBlackStrokeWidth = 1.dp
private val PureBlackStrokeTone = Color(0x33FFFFFF)

/**
 * The card surface's own fill plus the pure-black hairline. A drop-in for
 * `.background(EncoreColors.Card, shape)` that keeps the exact same fill
 * and adds the stroke only while Pure Black Mode is on. Reads the mode in
 * the draw phase, so flipping the toggle repaints every surface wearing it
 * without recomposition.
 */
fun Modifier.encoreCardSurface(
    shape: Shape = RectangleShape,
    elevated: Boolean = false,
): Modifier = drawBehind {
    val container = if (ThemeOptions.pureBlack) {
        EncoreColors.PureBlack
    } else if (elevated) {
        EncoreColors.CardElevatedGray
    } else {
        EncoreColors.CardGray
    }
    drawOutline(shape.createOutline(size, layoutDirection, this), container)
}.pureBlackEdge(shape)

/**
 * The hairline alone, for surfaces whose fill is not the card tone (a
 * translucent wash, the darker [EncoreColors.Surface] panel) or that
 * already paint their own background and only want the edge under them.
 */
fun Modifier.pureBlackEdge(shape: Shape = RectangleShape): Modifier = drawBehind {
    if (!ThemeOptions.pureBlack) return@drawBehind
    drawOutline(
        shape.createOutline(size, layoutDirection, this),
        PureBlackStrokeTone,
        style = Stroke(PureBlackStrokeWidth.toPx()),
    )
}
