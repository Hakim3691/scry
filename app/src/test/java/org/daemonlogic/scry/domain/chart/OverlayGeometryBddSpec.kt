package org.daemonlogic.scry.domain.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGeometryBddSpec {
    @Test
    fun `timeToX maps endpoints`() {
        val bounds =
            OverlayGeometry.buildBounds(
                times = listOf(0L, 1000L),
                prices = listOf(1.0, 2.0),
                left = 0f,
                top = 0f,
                right = 100f,
                bottom = 50f,
            )
        assertEquals(0f, OverlayGeometry.timeToX(0L, bounds), 0.01f)
        assertEquals(100f, OverlayGeometry.timeToX(1000L, bounds), 0.01f)
    }

    @Test
    fun `clampExpiryToRightEdge flags overflow`() {
        val bounds =
            OverlayGeometry.buildBounds(
                times = listOf(0L, 1000L),
                prices = listOf(1.0, 2.0),
                left = 0f,
                top = 0f,
                right = 100f,
                bottom = 50f,
            )
        val (x, overflow) = OverlayGeometry.clampExpiryToRightEdge(2000L, bounds)
        assertEquals(100f, x, 0.01f)
        assertTrue(overflow)
        assertEquals("+expiry", OverlayGeometry.expiryIndicator(overflow))
    }

    @Test
    fun `distanceToTarget and pending helpers`() {
        assertEquals(-5.0, OverlayGeometry.distanceToTarget(10.0, 15.0)!!, 0.001)
        assertTrue(OverlayGeometry.isPending(false))
        assertTrue(OverlayGeometry.gateEmphasis("TRADE"))
    }
}
