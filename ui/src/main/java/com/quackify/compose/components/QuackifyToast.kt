package com.quackify.compose.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.quackify.compose.theme.EncoreAnimation
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a toast stays on screen before dismissing itself. */
private const val TOAST_DURATION_MS = 2400L

/** Toasts with an action stay a little longer so the button can be reached. */
private const val TOAST_ACTION_DURATION_MS = 4000L

/** How long the toast takes to fade and rise in when it lands. */
private const val TOAST_ENTER_MS = 240

/** How long the toast takes to fade and sink out when its time is up. */
private const val TOAST_EXIT_MS = 200

/** How many toasts may be stacked above the player at the same time. */
private const val TOAST_MAX_STACK = 3

/** Horizontal distance the toast must be dragged before the release flings it away. */
private val TOAST_SWIPE_THRESHOLD = 72.dp

/** Gap between the message and the action button. */
private val TOAST_ACTION_SPACING = 8.dp

/** Vertical gap between stacked toasts. */
private val TOAST_STACK_SPACING = 6.dp

/** The sheet-layer bars hug the very bottom of the screen with this much air. */
private val SHEET_TOAST_BOTTOM_PADDING = 8.dp

/** Spotify's in-app toast surface, white like the real snackbar. */
private val QuackifyToastBackground = Color(0xFFFFFFFF)

private val QuackifyToastTextColor = Color(0xFF191414)

/** Spotify renders snackbar actions in their signature green. */
private val QuackifyToastActionColor = Color(0xFF1DB954)

/** A tappable action rendered next to the toast message. */
class QuackifyToastAction(
    val label: String,
    val onClick: () -> Unit,
)

/** One stacked toast: identity, message, optional action, how many times
 * the same message was shown back to back, and when its stay started — the
 * wall clock keeps the countdown honest across a handoff between the base
 * layer and a sheet layer, so a row that resumes after one shows only the
 * time the toast actually has left. */
data class QuackifyToastEntry(
    val id: Long,
    val message: String,
    val action: QuackifyToastAction?,
    val count: Int,
    val shownAt: Long,
    val durationMs: Long,
) {
    fun remainingMs(now: Long = System.currentTimeMillis()): Long =
        (shownAt + durationMs - now).coerceAtLeast(0L)
}

/**
 * State holder for the Spotify-style in-app toasts. `show()` can be called
 * from any callback; repeated messages bump the existing toast's counter
 * ("x2") instead of stacking a twin, while new messages stack on top of the
 * player with the oldest at the very top. Once [TOAST_MAX_STACK] toasts are
 * up, the next arrival drops the top-most one even if its time has not run
 * out yet.
 */
class QuackifyToastState {
    var entries by mutableStateOf<List<QuackifyToastEntry>>(emptyList())
        private set

    private var nextId = 0L

    /** How many sheet toast layers are currently on screen. While any stands,
     * the sheet layer owns the display and the base layer's rows stand down,
     * so one toast never shows twice at once. Only [SheetToastPopup] touches
     * the count, and only from the same module. */
    private var sheetLayerCount by mutableStateOf(0)

    val sheetLayers: Int get() = sheetLayerCount

    internal fun enterSheetLayer() {
        sheetLayerCount += 1
    }

    internal fun exitSheetLayer() {
        sheetLayerCount -= 1
    }

    fun show(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        val now = System.currentTimeMillis()
        val existing = entries.firstOrNull { it.message == text }
        if (existing != null) {
            // A repeat folds into the standing bar and restarts its stay.
            entries = entries.map { entry ->
                if (entry.id == existing.id) {
                    entry.copy(count = entry.count + 1, shownAt = now)
                } else {
                    entry
                }
            }
            return
        }
        val action = if (actionLabel != null && onAction != null) {
            QuackifyToastAction(actionLabel, onAction)
        } else {
            null
        }
        val stayMs = if (action != null) TOAST_ACTION_DURATION_MS else TOAST_DURATION_MS
        val fresh = QuackifyToastEntry(nextId++, text, action, 1, now, stayMs)
        val stacked = listOf(fresh) + entries
        entries = if (stacked.size > TOAST_MAX_STACK) {
            stacked.dropLast(stacked.size - TOAST_MAX_STACK)
        } else {
            stacked
        }
    }

    fun dismiss(id: Long) {
        entries = entries.filterNot { it.id == id }
    }

    fun clear() {
        entries = emptyList()
    }
}

@Composable
fun rememberQuackifyToastState(): QuackifyToastState = remember { QuackifyToastState() }

/**
 * The toast voice a modal sheet reads: a Material3 modal sheet is its own
 * window, stacked over the activity, so a toast rendered in the main window
 * sits behind it. A sheet that wants its toasts visible reads this local
 * (provided by whoever owns the state) and hosts [SheetToastPopup], which
 * rides the sheet's own window and draws above its surface.
 */
val LocalSheetToastState = compositionLocalOf<QuackifyToastState?> { null }

/**
 * The toast stack a sheet's own window shows: same rows, same order, laid
 * out in a plain column so the popup window wraps the bars themselves and
 * nothing underneath is left under an oversized, touch-eating overlay. The
 * bars sit at the very bottom of the screen, 8dp above its edge.
 *
 * [sheetVisible] is the host sheet's own liveness: the bars enter when the
 * sheet stands and exit as soon as it starts hiding, so the handoff back to
 * the base layer (which re-shows whatever stay the toast has left) is
 * animated on both ends instead of a blink.
 */
@Composable
fun SheetToastPopup(
    state: QuackifyToastState,
    sheetVisible: Boolean = true,
) {
    // One display voice: while this popup stands, the base layer stands down,
    // whether or not a toast is up right now — a toast fired under an open
    // sheet never flashes at the base position first.
    DisposableEffect(state) {
        state.enterSheetLayer()
        onDispose { state.exitSheetLayer() }
    }
    if (state.entries.isEmpty()) return
    val bottomPadPx = with(LocalDensity.current) { SHEET_TOAST_BOTTOM_PADDING.roundToPx() }
    val position = remember(bottomPadPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset = IntOffset(
                (windowSize.width - popupContentSize.width) / 2,
                windowSize.height - popupContentSize.height - bottomPadPx,
            )
        }
    }
    Popup(
        popupPositionProvider = position,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        QuackifyToastStackHost(state = state, active = sheetVisible)
    }
}

@Composable
private fun QuackifyToastStackHost(state: QuackifyToastState, active: Boolean) {
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(
        modifier = if (isLandscape) Modifier.wrapContentWidth() else Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TOAST_STACK_SPACING),
        horizontalAlignment = if (isLandscape) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        state.entries.reversed().forEach { entry ->
            QuackifyToastRow(
                entry = entry,
                state = state,
                isLandscape = isLandscape,
                active = active,
            )
        }
    }
}

/**
 * Spotify-style toast stack: white bars with dark text floating above the
 * mini player. The newest toast lands closest to the player and pushes the
 * older ones up; every toast can be swiped away horizontally, dismisses
 * itself after a few seconds, and repeated messages are folded into a
 * counter on the existing toast instead of a new bar. Portrait rows span
 * the full screen width, landscape rows hug their content.
 */
@Composable
fun QuackifyToastHost(
    state: QuackifyToastState,
    modifier: Modifier = Modifier,
) {
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // While a sheet's popup owns the display, these rows stand down (their
    // own exit animation runs) and hand the toast back with its remaining
    // stay once the last sheet closes.
    val sheetLayerOpen = state.sheetLayers > 0
    LazyColumn(
        modifier = modifier,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(TOAST_STACK_SPACING),
        horizontalAlignment = if (isLandscape) Alignment.CenterHorizontally else Alignment.Start,
        userScrollEnabled = false,
    ) {
        items(state.entries, key = { it.id }) { entry ->
            QuackifyToastRow(
                entry = entry,
                state = state,
                isLandscape = isLandscape,
                active = !sheetLayerOpen,
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = null,
                ),
            )
        }
    }
}

@Composable
private fun QuackifyToastRow(
    entry: QuackifyToastEntry,
    state: QuackifyToastState,
    isLandscape: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    // The row arrives composed with the flag down so the enter transition
    // runs for every arrival, and the flag rises on the next frame; the
    // timer brings it back down and only then drops the entry, so the exit
    // transition finishes inside the still-composed row.
    var visible by remember(entry.id) { mutableStateOf(false) }
    // While another layer owns the display (a sheet popup over this base
    // layer, a sheet hiding under this popup layer) the row parks: it exits
    // with its animation, its stay keeps burning on the wall clock, and
    // nobody dismisses it from here — the owning layer shows it, and the
    // row here resumes with whatever stay is left when it is active again.
    LaunchedEffect(entry.id, active) {
        if (!active) visible = false
    }
    LaunchedEffect(entry.id, entry.count, active) {
        if (!active) return@LaunchedEffect
        val remaining = entry.remainingMs()
        if (remaining <= 0L) {
            // Its stay burned out entirely while another layer had it.
            state.dismiss(entry.id)
            return@LaunchedEffect
        }
        visible = true
        delay(remaining)
        visible = false
        delay(TOAST_EXIT_MS.toLong())
        state.dismiss(entry.id)
    }

    val swipeThresholdPx = with(LocalDensity.current) { TOAST_SWIPE_THRESHOLD.toPx() }
    val xOffset = remember(entry.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            tween(TOAST_ENTER_MS, easing = EncoreAnimation.DecelerateInterpolator)
        ) + slideInVertically(
            animationSpec = tween(TOAST_ENTER_MS, easing = EncoreAnimation.DecelerateInterpolator),
            initialOffsetY = { it / 2 },
        ),
        exit = fadeOut(
            tween(TOAST_EXIT_MS, easing = LinearOutSlowInEasing)
        ) + slideOutVertically(
            animationSpec = tween(TOAST_EXIT_MS, easing = LinearOutSlowInEasing),
            targetOffsetY = { it / 2 },
        ),
    ) {
        Row(
            modifier = modifier
                .then(
                    if (isLandscape) Modifier.wrapContentWidth()
                    else Modifier.fillMaxWidth()
                )
                .offset { IntOffset(xOffset.value.roundToInt(), 0) }
                .pointerInput(entry.id) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch { xOffset.snapTo(xOffset.value + dragAmount) }
                        },
                        onDragEnd = {
                            if (abs(xOffset.value) > swipeThresholdPx) {
                                val direction = if (xOffset.value > 0f) 1f else -1f
                                scope.launch {
                                    xOffset.animateTo(direction * size.width.toFloat(), tween(180))
                                    state.dismiss(entry.id)
                                }
                            } else {
                                scope.launch { xOffset.animateTo(0f, spring()) }
                            }
                        },
                    )
                }
                .background(
                    QuackifyToastBackground,
                    if (isLandscape) RoundedCornerShape(12.dp) else RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (isLandscape) Arrangement.Center else Arrangement.Start,
        ) {
            Row(
                modifier = if (isLandscape) Modifier else Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = entry.message,
                    color = QuackifyToastTextColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = if (isLandscape) TextAlign.Center else TextAlign.Start,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isLandscape) Modifier else Modifier.weight(1f, fill = false),
                )
                if (entry.count > 1) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "x${entry.count}",
                        color = QuackifyToastTextColor.copy(alpha = 0.6f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            val currentAction = entry.action
            if (currentAction != null) {
                Spacer(modifier = Modifier.width(TOAST_ACTION_SPACING))
                Text(
                    text = currentAction.label,
                    color = QuackifyToastActionColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable {
                            currentAction.onClick()
                            state.dismiss(entry.id)
                        }
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}
