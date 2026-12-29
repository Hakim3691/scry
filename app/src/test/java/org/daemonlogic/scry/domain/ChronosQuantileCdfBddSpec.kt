package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChronosQuantileCdfBddSpec {
    @Test
    fun `basis adjustment math`() {
        val basis = PredictionTelemetryCalculator.basis(105.0, 100.0)
        assertEquals(5.0, basis, 1e-12)
        val adjusted = PredictionTelemetryCalculator.adjustedPriceToBeat(110.0, basis)
        assertEquals(105.0, adjusted, 1e-12)
        val adjusted2 = PredictionTelemetryCalculator.adjustedPriceToBeat(110.0, 105.0, 100.0)
        assertEquals(105.0, adjusted2, 1e-12)
    }

    @Test
    fun `cdf linear interpolation`() {
        val q = doubleArrayOf(90.0, 92.0, 94.0, 96.0, 98.0, 100.0, 102.0, 104.0, 106.0)
        val fMid = QuantileProbabilityEstimator.cdf(q, 98.0)
        assertEquals(0.5, fMid, 1e-9)
        val fLow = QuantileProbabilityEstimator.cdf(q, 91.0)
        assertTrue(fLow in 0.1..0.2)
    }

    @Test
    fun `cdf clamps at tails`() {
        val q = doubleArrayOf(90.0, 92.0, 94.0, 96.0, 98.0, 100.0, 102.0, 104.0, 106.0)
        val fFarLow = QuantileProbabilityEstimator.cdf(q, -1000.0)
        assertEquals(0.0, fFarLow, 1e-12)
        val fFarHigh = QuantileProbabilityEstimator.cdf(q, 10000.0)
        assertEquals(1.0, fFarHigh, 1e-12)
        val est = QuantileProbabilityEstimator.estimate(q, -1000.0)
        assertEquals(1.0, est.pUp, 1e-12)
        assertEquals(0.0, est.pDown, 1e-12)
    }

    @Test
    fun `up down probabilities from quantiles`() {
        val q = doubleArrayOf(90.0, 92.0, 94.0, 96.0, 98.0, 100.0, 102.0, 104.0, 106.0)
        val adjustedTarget = 98.0
        val (pUp, pDown) = PredictionTelemetryCalculator.upDownProbabilities(q, adjustedTarget)
        assertEquals(0.5, pUp, 1e-9)
        assertEquals(0.5, pDown, 1e-9)
        assertEquals("UP", PredictionTelemetryCalculator.predictedDirection(0.6))
        assertEquals("DOWN", PredictionTelemetryCalculator.predictedDirection(0.4))
    }

    @Test
    fun `up down hit rate calculation`() {
        val rows =
            listOf(
                PredictionEntity(id = "1", symbol = "BNB", horizonId = "5m", horizonLabel = "5", modelType = "m", minutes = 5, issuedTimestamp = 0, targetTimestamp = 0, basePrice = 100.0, predictedPrice = 100.0, upperBound = 101.0, lowerBound = 99.0, muK = 0.0, muP = 0.0, muAlpha = 0.0, settled = true, realizedPrice = 101.0, pUp = 0.6, venuePriceToBeat = 100.0),
                PredictionEntity(id = "2", symbol = "BNB", horizonId = "5m", horizonLabel = "5", modelType = "m", minutes = 5, issuedTimestamp = 0, targetTimestamp = 0, basePrice = 100.0, predictedPrice = 100.0, upperBound = 101.0, lowerBound = 99.0, muK = 0.0, muP = 0.0, muAlpha = 0.0, settled = true, realizedPrice = 99.0, pUp = 0.4, venuePriceToBeat = 100.0),
            )
        val result = UpDownHitRate.calculate(rows)
        assertEquals(2, result.hits)
        assertEquals(2, result.total)
        assertEquals(100.0, result.rate, 1e-12)
        val empty = UpDownHitRate.calculate(emptyList())
        assertEquals(0, empty.total)
        assertEquals("Hit: -- (0/0)", UpDownHitRate.format(empty))
    }

    @Test
    fun `actual direction helper`() {
        assertEquals("UP", PredictionTelemetryCalculator.actualDirection(101.0, 100.0))
        assertEquals("DOWN", PredictionTelemetryCalculator.actualDirection(99.0, 100.0))
        assertEquals(62.5, PredictionTelemetryCalculator.upDownHitRate(5, 8), 1e-12)
        assertEquals(0.0, PredictionTelemetryCalculator.upDownHitRate(0, 0), 1e-12)
    }
}
