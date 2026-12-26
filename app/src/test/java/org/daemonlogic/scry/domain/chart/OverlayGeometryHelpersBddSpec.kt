package org.daemonlogic.scry.domain.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGeometryHelpersBddSpec {
    @Test
    fun `settlementLabel returns pending for unsettled`() {
        assertEquals("Pending Settlement", OverlayGeometry.settlementLabel(false, null))
        assertEquals("Pending Settlement", OverlayGeometry.settlementLabel(false, true))
    }

    @Test
    fun `settlementLabel returns hit or miss for settled`() {
        assertEquals("Settled (hit)", OverlayGeometry.settlementLabel(true, true))
        assertEquals("Settled (miss)", OverlayGeometry.settlementLabel(true, false))
        assertEquals("Settled (miss)", OverlayGeometry.settlementLabel(true, null))
    }

    @Test
    fun `gateMuted is true for wide cone and no trade`() {
        assertTrue(OverlayGeometry.gateMuted("WIDE CONE"))
        assertTrue(OverlayGeometry.gateMuted("NO TRADE"))
        assertFalse(OverlayGeometry.gateMuted("TRADE"))
    }

    @Test
    fun `collisionAvoidance de-duplicates marker ids`() {
        assertEquals(
            listOf("a", "b"),
            OverlayGeometry.collisionAvoidance(listOf("a", "a", "b", "b")),
        )
    }

    @Test
    fun `isPendingSettlement mirrors settled flag`() {
        assertTrue(OverlayGeometry.isPendingSettlement(false))
        assertFalse(OverlayGeometry.isPendingSettlement(true))
    }
}
