package com.monitum.app.ui.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class DragDropState(
    val listState: LazyListState,
    private val headerCount: Int,
    private val edgeThresholdPx: Float,
    private val scope: CoroutineScope,
    private val haptic: HapticFeedback,
    private val keysProvider: () -> List<Any>,
    private val onMove: (Int, Int) -> Unit,
    private val onDragEnd: () -> Unit
) {
    var draggedItemKey by mutableStateOf<Any?>(null)
        private set
    var draggedDistance by mutableFloatStateOf(0f)
        private set

    internal val scrollChannel = Channel<Float>(Channel.CONFLATED)
    private var lastAutoScrollSpeed = 0f
    private var lastDragDirection = 0f

    fun isDragging(key: Any): Boolean = draggedItemKey == key

    fun onDragStart(pointerOffset: Offset) {
        val hitItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val logicalIdx = info.index - headerCount
            logicalIdx >= 0 &&
                logicalIdx < keysProvider().size &&
                pointerOffset.y >= info.offset &&
                pointerOffset.y <= info.offset + info.size
        } ?: return

        val logicalIdx = hitItem.index - headerCount
        val key = keysProvider().getOrNull(logicalIdx) ?: return
        draggedItemKey = key
        draggedDistance = 0f
        lastAutoScrollSpeed = 0f
        lastDragDirection = 0f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun onDrag(deltaY: Float) {
        if (draggedItemKey == null) return
        if (deltaY != 0f) {
            lastDragDirection = deltaY
        }
        draggedDistance += deltaY
        evaluateSwapAndEdgeScroll(lastDragDirection)
    }

    fun onDragFinish() {
        val wasDragging = draggedItemKey != null
        draggedItemKey = null
        draggedDistance = 0f
        lastAutoScrollSpeed = 0f
        lastDragDirection = 0f
        scrollChannel.trySend(0f)
        if (wasDragging) {
            onDragEnd()
        }
    }

    internal fun evaluateSwapAndEdgeScroll(directionOverride: Float = lastDragDirection) {
        val key = draggedItemKey ?: return
        val visible = listState.layoutInfo.visibleItemsInfo
        val currentInfo = visible.firstOrNull { it.key == key } ?: return
        val currentLogical = currentInfo.index - headerCount
        if (currentLogical < 0) return

        val prevInfo = visible.firstOrNull { it.index == currentInfo.index - 1 }
            ?.takeIf { it.index - headerCount >= 0 }
        val nextInfo = visible.firstOrNull { it.index == currentInfo.index + 1 }
            ?.takeIf { it.index - headerCount < keysProvider().size }

        val swap = DragReorderMath.findSwap(
            current = currentInfo.toBounds(headerCount),
            draggedDistance = draggedDistance,
            direction = directionOverride,
            prev = prevInfo?.toBounds(headerCount),
            next = nextInfo?.toBounds(headerCount)
        )

        if (swap != null) {
            val anchorIndex = listState.firstVisibleItemIndex
            val anchorOffset = listState.firstVisibleItemScrollOffset
            onMove(swap.fromIndex, swap.toIndex)
            draggedDistance += swap.distanceDelta
            if (swap.fromIndex == 0 || swap.toIndex == 0 || anchorIndex >= headerCount) {
                scope.launch {
                    listState.requestScrollToItem(anchorIndex, anchorOffset)
                }
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }

        val updatedInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: currentInfo
        val dragTop = updatedInfo.offset + draggedDistance
        val dragBottom = dragTop + updatedInfo.size
        val speed = DragReorderMath.computeEdgeAutoScrollSpeed(
            dragTop = dragTop,
            dragBottom = dragBottom,
            viewportStart = listState.layoutInfo.viewportStartOffset.toFloat(),
            viewportEnd = listState.layoutInfo.viewportEndOffset.toFloat(),
            edgeThresholdPx = edgeThresholdPx
        )
        if (speed != lastAutoScrollSpeed) {
            lastAutoScrollSpeed = speed
            scrollChannel.trySend(speed)
        }
    }
}

private fun LazyListItemInfo.toBounds(headerCount: Int) = DragItemBounds(
    logicalIndex = index - headerCount,
    offset = offset,
    size = size
)

@Composable
fun rememberDragDropState(
    listState: LazyListState,
    headerCount: Int = 0,
    keysProvider: () -> List<Any>,
    onMove: (Int, Int) -> Unit,
    onDragEnd: () -> Unit
): DragDropState {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 72.dp.toPx() }
    val latestKeysProvider by rememberUpdatedState(keysProvider)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    val state = remember(listState, headerCount) {
        DragDropState(
            listState = listState,
            headerCount = headerCount,
            edgeThresholdPx = edgeThresholdPx,
            scope = scope,
            haptic = haptic,
            keysProvider = { latestKeysProvider() },
            onMove = { from, to -> latestOnMove(from, to) },
            onDragEnd = { latestOnDragEnd() }
        )
    }

    LaunchedEffect(state) {
        var currentSpeed = 0f
        while (true) {
            val incoming = state.scrollChannel.tryReceive().getOrNull()
            if (incoming != null) {
                currentSpeed = incoming
            }
            if (currentSpeed == 0f || state.draggedItemKey == null) {
                currentSpeed = state.scrollChannel.receive()
                continue
            }
            withFrameMillis { }
            val consumed = state.listState.scrollBy(currentSpeed)
            if (consumed != 0f) {
                state.evaluateSwapAndEdgeScroll(currentSpeed)
            }
        }
    }

    return state
}

fun Modifier.dragContainer(
    dragDropState: DragDropState,
    enabled: Boolean = true
): Modifier = if (enabled) {
    this.pointerInput(dragDropState) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset -> dragDropState.onDragStart(offset) },
            onDrag = { change, dragAmount ->
                change.consume()
                dragDropState.onDrag(dragAmount.y)
            },
            onDragEnd = { dragDropState.onDragFinish() },
            onDragCancel = { dragDropState.onDragFinish() }
        )
    }
} else {
    this
}

@Composable
fun LazyItemScope.DraggableItem(
    itemKey: Any,
    dragDropState: DragDropState,
    modifier: Modifier = Modifier,
    content: @Composable (isDragging: Boolean) -> Unit
) {
    val isDragging = dragDropState.isDragging(itemKey)
    val translationY = if (isDragging) dragDropState.draggedDistance else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isDragging) Modifier else Modifier.animateItem())
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                this.translationY = translationY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
    ) {
        content(isDragging)
    }
}
