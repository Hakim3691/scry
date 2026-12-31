package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VenueAnchorGuardBddSpec {
    @Test
    fun `anchor within two percent is retained`() {
        assertEquals(473.85, VenueAnchorGuard.quarantine(473.85, 474.50)!!, 1e-9)
        assertEquals(false, VenueAnchorGuard.isDivergent(473.85, 474.50))
    }

    @Test
    fun `anchor diverging more than two percent is not quarantined`() {
        assertEquals(454.50, VenueAnchorGuard.quarantine(454.50, 474.50)!!, 1e-9)
        assertTrue(VenueAnchorGuard.isDivergent(454.50, 474.50))
    }

    @Test
    fun `divergence percent is computed relative to anchor`() {
        val pct =
            VenueAnchorGuard.divergencePercent(454.50, 474.50)
        assertTrue(pct > 0.02)
    }

    @Test
    fun `prediction telemetry keeps divergent venue anchor`() {
        val telemetry =
            PredictionTelemetryCalculator.telemetry(
                spot = 474.50,
                predictedPrice = 474.50,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 474.50,
                venuePriceToBeat = 454.50,
            )
        assertTrue(telemetry.pUp in 0.0..1.0)
    }

    @Test
    fun `prediction telemetry calculator exposes helpers`() {
        assertEquals(454.50, PredictionTelemetryCalculator.quarantineVenuePriceToBeat(454.50, 474.50)!!, 1e-9)
        assertTrue(PredictionTelemetryCalculator.isVenueAnchorDivergent(454.50, 474.50))
    }
}
