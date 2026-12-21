package com.quackify.compose.playlist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * - Long-press activation on drag handle ≡
 * - Real-time vertical translation with smooth target swapping
 * - Elevation z-index lift during drag
 * - Spring animation to settle into dropped position
 */
class ReorderableLazyListState(
    val listState: LazyListState,
    private val scope: CoroutineScope,
    private val onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    private val onDragEnd: () -> Unit
) {
    var draggingItemKey by mutableStateOf<Any?>(null)
        private set

    var draggingItemIndex by mutableStateOf<Int?>(null)
        private set

    val draggedDistance = Animatable(0f)

    private val scrollChannel = Channel<Float>(Channel.CONFLATED)

    init {
        scope.launch {
            for (delta in scrollChannel) {
                listState.dispatchRawDelta(delta)
            }
        }
    }

    private val currentDraggingItem: LazyListItemInfo?
        get() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == draggingItemKey }

    fun onDragStart(key: Any) {
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        draggingItemKey = key
        draggingItemIndex = item.index
        scope.launch {
            draggedDistance.snapTo(0f)
        }
    }

    fun onDrag(dragAmount: Offset) {
        val current = currentDraggingItem ?: return
        scope.launch {
            draggedDistance.snapTo(draggedDistance.value + dragAmount.y)

            val currentStart = current.offset + draggedDistance.value
            val currentEnd = currentStart + current.size
            val middle = (currentStart + currentEnd) / 2f

            val targetItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                item.key != draggingItemKey && middle >= item.offset && middle <= (item.offset + item.size)
            }

            if (targetItem != null) {
                val fromIndex = current.index
                val toIndex = targetItem.index
                if (fromIndex != toIndex) {
                    // The dragged row's slot does not shift by its own height
                    // when it passes a row of another height: moving down it
                    // lands below the target — a shift of the target's height
                    // plus everything in between — and moving up it lands on
                    // the target's own top. The old slot-start delta assumed
                    // equal heights, so a tall or short row leapt away from
                    // the finger the moment it passed one and swapped
                    // straight back — the more its height differed from its
                    // neighbours, the harder it fought the drag.
                    val slotShift = if (toIndex > fromIndex) {
                        (targetItem.offset - current.offset + targetItem.size - current.size).toFloat()
                    } else {
                        (targetItem.offset - current.offset).toFloat()
                    }
                    draggedDistance.snapTo(draggedDistance.value - slotShift)
                    onMove(fromIndex, toIndex)
                    draggingItemIndex = toIndex
                }
            }

            val viewportStart = listState.layoutInfo.viewportStartOffset
            val viewportEnd = listState.layoutInfo.viewportEndOffset
            // A quiet slice of the viewport, not a fraction of the dragged
            // row: a row taller than the viewport sits inside both edge
            // zones at once, the up-edge won every frame, and the row ran
            // away on its own. The edge only follows the way the finger is
            // moving, and only while it is moving.
            val scrollThreshold = (viewportEnd - viewportStart) * 0.1f

            if (dragAmount.y < 0f && currentStart < viewportStart + scrollThreshold) {
                scrollChannel.trySend(-(viewportStart + scrollThreshold - currentStart) * 0.2f)
            } else if (dragAmount.y > 0f && currentEnd > viewportEnd - scrollThreshold) {
                scrollChannel.trySend((currentEnd - (viewportEnd - scrollThreshold)) * 0.2f)
            }
        }
    }

    fun onDragStopped() {
        scope.launch {
            draggedDistance.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
            draggingItemKey = null
            draggingItemIndex = null
            onDragEnd()
        }
    }
}

@Composable
fun rememberReorderableLazyListState(
    listState: LazyListState,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onDragEnd: () -> Unit = {}
): ReorderableLazyListState {
    val scope = rememberCoroutineScope()
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    return remember(listState) {
        ReorderableLazyListState(
            listState = listState,
            scope = scope,
            onMove = { from, to -> currentOnMove(from, to) },
            onDragEnd = { currentOnDragEnd() }
        )
    }
}

fun Modifier.dragHandle(
    state: ReorderableLazyListState,
    key: Any
): Modifier = this.pointerInput(key) {
    detectDragGesturesAfterLongPress(
        onDragStart = { state.onDragStart(key) },
        onDrag = { change, dragAmount ->
            change.consume()
            state.onDrag(dragAmount)
        },
        onDragEnd = { state.onDragStopped() },
        onDragCancel = { state.onDragStopped() }
    )
}
