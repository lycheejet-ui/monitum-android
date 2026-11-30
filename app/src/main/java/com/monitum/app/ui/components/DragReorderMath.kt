package com.monitum.app.ui.components

data class DragItemBounds(
    val logicalIndex: Int,
    val offset: Int,
    val size: Int
)

data class DragSwapResult(
    val fromIndex: Int,
    val toIndex: Int,
    val distanceDelta: Float
)

/**
 * Pure symmetric bidirectional swap & distance compensation calculator for variable-height LazyColumn items.
 * Uses active pointer drag direction (not sign of draggedDistance) so variable-height swaps never bounce back.
 */
object DragReorderMath {
    fun findSwap(
        current: DragItemBounds,
        draggedDistance: Float,
        direction: Float,
        prev: DragItemBounds?,
        next: DragItemBounds?
    ): DragSwapResult? {
        val dragTop = current.offset + draggedDistance
        val dragBottom = dragTop + current.size

        if (direction < 0f && prev != null) {
            val prevMidpoint = prev.offset + prev.size / 2f
            if (dragTop < prevMidpoint) {
                val shift = (current.offset - prev.offset).toFloat()
                return DragSwapResult(
                    fromIndex = current.logicalIndex,
                    toIndex = prev.logicalIndex,
                    distanceDelta = shift
                )
            }
        }

        if (direction > 0f && next != null) {
            val nextMidpoint = next.offset + next.size / 2f
            if (dragBottom > nextMidpoint) {
                val shift = ((next.offset + next.size) - (current.offset + current.size)).toFloat()
                return DragSwapResult(
                    fromIndex = current.logicalIndex,
                    toIndex = next.logicalIndex,
                    distanceDelta = -shift
                )
            }
        }

        return null
    }

    fun computeEdgeAutoScrollSpeed(
        dragTop: Float,
        dragBottom: Float,
        viewportStart: Float,
        viewportEnd: Float,
        edgeThresholdPx: Float,
        maxStepPx: Float = 24f
    ): Float {
        if (edgeThresholdPx <= 0f) return 0f
        val topOverlap = (viewportStart + edgeThresholdPx) - dragTop
        if (topOverlap > 0f) {
            val ratio = (topOverlap / edgeThresholdPx).coerceIn(0f, 1f)
            return -maxStepPx * ratio
        }
        val bottomOverlap = dragBottom - (viewportEnd - edgeThresholdPx)
        if (bottomOverlap > 0f) {
            val ratio = (bottomOverlap / edgeThresholdPx).coerceIn(0f, 1f)
            return maxStepPx * ratio
        }
        return 0f
    }
}
