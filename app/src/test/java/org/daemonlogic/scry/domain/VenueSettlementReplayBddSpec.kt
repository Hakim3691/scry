package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VenueSettlementReplayBddSpec {
    @Test
    fun `given venue final above venue price to beat then outcome is UP`() {
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.8,
                realizedPrice = 106.0,
                realizedVenuePrice = 106.0,
                venuePriceToBeat = 105.0,
            )
        assertEquals(0.04, settled!!.brierContribution, 1e-9)
        assertEquals("UP", PredictionTelemetryCalculator.actualDirection(106.0, 105.0))
    }

    @Test
    fun `given venue final below venue price to beat then outcome is DOWN`() {
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.8,
                realizedPrice = 99.0,
                realizedVenuePrice = 104.0,
                venuePriceToBeat = 105.0,
            )
        assertEquals(0.64, settled!!.brierContribution, 1e-9)
        assertEquals("DOWN", PredictionTelemetryCalculator.actualDirection(104.0, 105.0))
    }

    @Test
    fun `given the 1710 mismatch where binance spot is up but venue final is down then outcome follows venue`() {
        // Binance spot (realizedPrice) closed above base -> would be UP on binance.
        // Venue final closed below venue price to beat -> DOWN. Settlement must follow venue.
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.75,
                realizedPrice = 103.0,
                realizedVenuePrice = 104.0,
                venuePriceToBeat = 105.0,
            )
        // outcome DOWN (0.0): brier = (0.75 - 0)^2
        assertEquals(0.5625, settled!!.brierContribution, 1e-9)
        assertEquals("DOWN", PredictionTelemetryCalculator.actualDirection(104.0, 105.0))
    }

    @Test
    fun `given null venue price to beat path uses base price and binance spot`() {
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.6,
                realizedPrice = 102.0,
            )
        // venuePriceToBeat defaults to basePrice (100), realizedVenuePrice defaults to realizedPrice (102) -> UP
        assertEquals(0.16, settled!!.brierContribution, 1e-9)
    }

    @Test
    fun `given non-positive realized price then settled telemetry is null`() {
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.6,
                realizedPrice = 0.0,
            )
        assertNull(settled)
    }

    @Test
    fun `actualDirection ties at equality resolve to UP`() {
        assertEquals("UP", PredictionTelemetryCalculator.actualDirection(105.0, 105.0))
    }
}
