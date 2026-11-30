package com.monitum.app

import com.monitum.app.ui.components.DragItemBounds
import com.monitum.app.ui.components.DragReorderMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DragReorderMathTest {

    private fun layoutPositions(heights: List<Int>, spacing: Int = 12): List<DragItemBounds> {
        var y = 0
        return heights.mapIndexed { idx, h ->
            val bounds = DragItemBounds(idx, y, h)
            y += h + spacing
            bounds
        }
    }

    private fun simulateDrag(
        initialHeights: List<Int>,
        startIdx: Int,
        stepDeltas: List<Float>
    ): List<Int> {
        val order = initialHeights.indices.toMutableList()
        var draggedIdx = startIdx
        var draggedDist = 0f

        for (delta in stepDeltas) {
            draggedDist += delta
            var keepChecking = true
            while (keepChecking) {
                val bounds = layoutPositions(order.map { initialHeights[it] })
                val current = bounds[draggedIdx]
                val prev = bounds.getOrNull(draggedIdx - 1)
                val next = bounds.getOrNull(draggedIdx + 1)
                val swap = DragReorderMath.findSwap(current, draggedDist, delta, prev, next)
                if (swap != null) {
                    val item = order.removeAt(swap.fromIndex)
                    order.add(swap.toIndex, item)
                    draggedIdx = swap.toIndex
                    draggedDist += swap.distanceDelta
                } else {
                    keepChecking = false
                }
            }
        }
        return order
    }

    @Test
    fun upwardAndDownwardSwaps_areStrictlySymmetric_forEqualAndUnequalHeights() {
        val equal = listOf(100, 100, 100, 100, 100)
        // 1. Move first to last
        assertEquals(listOf(1, 2, 3, 4, 0), simulateDrag(equal, 0, List(10) { 50f }))
        // 2. Move last to first
        assertEquals(listOf(4, 0, 1, 2, 3), simulateDrag(equal, 4, List(10) { -50f }))
        // 3. Move 2nd above 1st
        assertEquals(listOf(1, 0, 2, 3, 4), simulateDrag(equal, 1, listOf(-65f)))
        // 4. Move 1st below 2nd
        assertEquals(listOf(1, 0, 2, 3, 4), simulateDrag(equal, 0, listOf(65f)))

        // 5 & 6. Unequal heights (e.g. expanded vs collapsed groups): middle up 2 & down 2
        val unequal = listOf(80, 280, 90, 320, 100)
        // Drag tall item at index 3 upward by -395px (past index 2=90+12 and index 1=280+12, stopping before index 0=80)
        val movedUp = simulateDrag(unequal, 3, List(11) { -35f }) // -385px
        assertEquals(listOf(0, 3, 1, 2, 4), movedUp)

        // Drag tall item at index 1 downward past index 2 (90+12) and index 3 (320+12), stopping before index 4
        val movedDown = simulateDrag(unequal, 1, List(9) { 35f }) // +315px
        assertEquals(listOf(0, 2, 3, 1, 4), movedDown)
    }

    @Test
    fun unequalHeightSwap_maintainsExactVisualPositionAndDoesNotBounceBack() {
        val bounds = layoutPositions(listOf(80, 300, 80), spacing = 12)
        // Item 1 (offset=92, size=300) dragged up by -53px (crosses item 0 midpoint 40)
        val upSwap = DragReorderMath.findSwap(bounds[1], -53f, -53f, bounds[0], bounds[2])
        assertNotNull(upSwap)
        assertEquals(0, upSwap!!.toIndex)
        val newDistAfterUp = -53f + upSwap.distanceDelta // +39f (> 0, because 300px > 80px!)
        val visualTopBefore = bounds[1].offset + (-53f)
        val visualTopAfter = bounds[0].offset + newDistAfterUp
        assertEquals(visualTopBefore, visualTopAfter, 0.01f)

        // Continuing upward drag with slightly positive draggedDist must NOT bounce back down!
        val swappedBounds = layoutPositions(listOf(300, 80, 80), spacing = 12)
        assertNull(
            DragReorderMath.findSwap(
                swappedBounds[0],
                newDistAfterUp - 10f,
                -10f,
                null,
                swappedBounds[1]
            )
        )

        // Item 1 dragged down by +53px (crosses item 2 midpoint 404+40=444)
        val downSwap = DragReorderMath.findSwap(bounds[1], +53f, +53f, bounds[0], bounds[2])
        assertNotNull(downSwap)
        assertEquals(2, downSwap!!.toIndex)
        val newItem1Offset = 92 + 80 + 12
        val downVisualBefore = bounds[1].offset + 53f
        val downVisualAfter = newItem1Offset + (53f + downSwap.distanceDelta)
        assertEquals(downVisualBefore, downVisualAfter, 0.01f)
    }

    @Test
    fun edgeAutoScroll_isSymmetricAtTopAndBottomViewport() {
        val topSpeed = DragReorderMath.computeEdgeAutoScrollSpeed(
            dragTop = 10f,
            dragBottom = 110f,
            viewportStart = 0f,
            viewportEnd = 1000f,
            edgeThresholdPx = 100f
        )
        val bottomSpeed = DragReorderMath.computeEdgeAutoScrollSpeed(
            dragTop = 890f,
            dragBottom = 990f,
            viewportStart = 0f,
            viewportEnd = 1000f,
            edgeThresholdPx = 100f
        )
        val middleSpeed = DragReorderMath.computeEdgeAutoScrollSpeed(
            dragTop = 400f,
            dragBottom = 500f,
            viewportStart = 0f,
            viewportEnd = 1000f,
            edgeThresholdPx = 100f
        )
        assertTrue(topSpeed < 0f)
        assertEquals(-topSpeed, bottomSpeed, 0.01f)
        assertEquals(0f, middleSpeed, 0.01f)
        assertNull(DragReorderMath.findSwap(DragItemBounds(0, 0, 100), -20f, -20f, null, null))
    }
}
