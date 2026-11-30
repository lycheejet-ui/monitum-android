package com.monitum.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex

class DragDropState(
    private val listState: LazyListState,
    private val headerCount: Int = 0,
    private val onMove: (Int, Int) -> Unit,
    private val onDragEnd: () -> Unit
) {
    var draggedItemIndex by mutableStateOf<Int?>(null)
        private set
    var draggedDistance by mutableFloatStateOf(0f)
        private set

    fun onDragStart(itemIndex: Int) {
        draggedItemIndex = itemIndex
        draggedDistance = 0f
    }

    fun onDrag(deltaY: Float) {
        val currentIdx = draggedItemIndex ?: return
        draggedDistance += deltaY

        val layoutIndex = currentIdx + headerCount
        val currentInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == layoutIndex }
            ?: return
        val itemCenter = currentInfo.offset + currentInfo.size / 2f + draggedDistance

        val targetInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val logicalIndex = info.index - headerCount
            logicalIndex >= 0 &&
                logicalIndex != currentIdx &&
                itemCenter in info.offset.toFloat()..(info.offset + info.size).toFloat()
        }

        if (targetInfo != null) {
            val targetLogical = targetInfo.index - headerCount
            val offsetDiff = targetInfo.offset - currentInfo.offset
            onMove(currentIdx, targetLogical)
            draggedItemIndex = targetLogical
            draggedDistance -= offsetDiff
        }
    }

    fun onDragFinish() {
        if (draggedItemIndex != null) {
            draggedItemIndex = null
            draggedDistance = 0f
            onDragEnd()
        }
    }
}

@Composable
fun rememberDragDropState(
    listState: LazyListState,
    headerCount: Int = 0,
    onMove: (Int, Int) -> Unit,
    onDragEnd: () -> Unit
): DragDropState = remember(listState, headerCount) {
    DragDropState(listState, headerCount, onMove, onDragEnd)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DraggableItemContainer(
    itemIndex: Int,
    dragDropState: DragDropState,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (isDragging: Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val isDragging = dragDropState.draggedItemIndex == itemIndex
    val translationY = if (isDragging) dragDropState.draggedDistance else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                this.translationY = translationY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
            .then(
                if (enabled) {
                    Modifier.pointerInput(itemIndex) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragDropState.onDragStart(itemIndex)
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragDropState.onDrag(dragAmount.y)
                            },
                            onDragEnd = { dragDropState.onDragFinish() },
                            onDragCancel = { dragDropState.onDragFinish() }
                        )
                    }
                } else {
                    Modifier
                }
            )
    ) {
        content(isDragging)
    }
}
