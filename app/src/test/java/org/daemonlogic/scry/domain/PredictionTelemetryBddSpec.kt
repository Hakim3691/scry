package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Focused checks for the prediction-market telemetry columns and the 95% cone scale.
 *
 * The event is always "the price finishes above the issue spot". The market ask is a
 * modelled baseline (risk-neutral 0.50 plus the modelled half-spread), not an observed
 * venue quote, so the net-edge formula is pinned against that constant.
 */
class PredictionTelemetryBddSpec {
    // ------------------------------------------------------------ quantiles / pUp

    @Test
    fun `given a drift forecast when quantiles are built then the median is the expected price and the grid rises`() {
        val spot = 100.0
        val expectedReturn = 0.02
        val sigma = 0.01

        val quantiles = PredictionTelemetryCalculator.quantiles(spot, expectedReturn, sigma)

        assertEquals(9, quantiles.size)
        assertEquals(spot * exp(expectedReturn), quantiles[4], 1e-9)
        for (index in 1 until quantiles.size) {
            assertTrue("quantile $index must sit above quantile ${index - 1}", quantiles[index] > quantiles[index - 1])
        }
    }

    @Test
    fun `given up flat and down forecasts when telemetry is built then probabilities sum to one and follow the drift`() {
        val up = PredictionTelemetryCalculator.telemetry(100.0, 105.0, 0.05, 0.01, 99.9)
        val flat = PredictionTelemetryCalculator.telemetry(100.0, 100.0, 0.0, 0.01, 100.0)
        val down = PredictionTelemetryCalculator.telemetry(100.0, 95.0, -0.05, 0.01, 100.1)

        assertTrue("up forecast must put pUp above one half", up.pUp > 0.5)
        assertTrue("down forecast must put pUp below one half", down.pUp < 0.5)
        assertEquals(0.5, flat.pUp, 1e-9)
        assertEquals(1.0, up.pUp + up.pDown, 1e-12)
        assertEquals(1.0, flat.pUp + flat.pDown, 1e-12)
        assertEquals(1.0, down.pUp + down.pDown, 1e-12)
    }

    // ------------------------------------------------------ market baseline / gate

    @Test
    fun `given a new prediction when telemetry is built then the ask is the modeled baseline and net edge uses it`() {
        val result =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 105.0,
                expectedReturn = 0.05,
                sigma = 0.01,
                oracleReference = 99.5,
                spreadBufferUsd = 0.02,
            )

        assertEquals(0.52, PredictionTelemetryCalculator.DEFAULT_MARKET_YES_ASK, 1e-12)
        assertEquals(
            "The ask must stay the modelled baseline, not a value derived from the book",
            PredictionTelemetryCalculator.DEFAULT_MARKET_YES_ASK,
            result.marketYesAskPrice,
            0.0,
        )
        assertEquals(
            abs(result.pUp - result.marketYesAskPrice) - PredictionTelemetryCalculator.FEE_BUFFER,
            result.netEdge,
            1e-12,
        )
        assertEquals(0.5, result.oracleBasisOffsetUsd, 1e-12)
    }

    @Test
    fun `given a missing oracle reference when telemetry is built then the basis offset is zero`() {
        val result =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 0.0,
            )

        assertEquals(0.0, result.oracleBasisOffsetUsd, 0.0)
    }

    @Test
    fun `given strong drift when gated then the reason is TRADE and given no drift it is not`() {
        val strong =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 105.0,
                expectedReturn = 0.05,
                sigma = 0.001,
                oracleReference = 100.0,
            )
        val flat =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
            )

        assertEquals(MarketEdgeEvaluator.REASON_OK, strong.gateReason)
        assertTrue("A flat forecast must not pass the edge gate", flat.gateReason != MarketEdgeEvaluator.REASON_OK)
    }

    // ----------------------------------------------------------- proper scores

    @Test
    fun `given settled outcomes when scored then brier and log loss follow their formulas`() {
        val p = 0.8

        assertEquals(0.04, PredictionTelemetryCalculator.brierContribution(p, 1.0), 1e-12)
        assertEquals(0.64, PredictionTelemetryCalculator.brierContribution(p, 0.0), 1e-12)
        assertEquals(-ln(0.8), PredictionTelemetryCalculator.logLossContribution(p, 1.0), 1e-12)
        assertEquals(-ln(0.2), PredictionTelemetryCalculator.logLossContribution(p, 0.0), 1e-12)
        assertTrue(
            "A zero probability must clamp instead of returning infinity",
            PredictionTelemetryCalculator.logLossContribution(0.0, 1.0).isFinite(),
        )
    }

    @Test
    fun `given a legacy row with no stored pUp when telemetry is restored then the bounds give the probability`() {
        val base = 100.0
        val sigma = 0.01
        val predicted = base * exp(0.02)
        val upper = base * exp(0.02 + 2.0 * sigma)
        val lower = base * exp(0.02 - 2.0 * sigma)

        val restored =
            PredictionTelemetryCalculator.restoredTelemetry(
                basePrice = base,
                predictedPrice = predicted,
                upperBound = upper,
                lowerBound = lower,
                storedPUp = 0.0,
            )

        assertEquals(1.0, restored.pUp + restored.pDown, 1e-12)
        assertTrue("A positive drift recovered from the bounds must favour up", restored.pUp > 0.9)
        assertEquals(0.52, restored.marketYesAskPrice, 1e-12)
        assertEquals(
            abs(restored.pUp - 0.52) - PredictionTelemetryCalculator.FEE_BUFFER,
            restored.netEdge,
            1e-12,
        )
    }

    @Test
    fun `given a flat legacy row when the probability is recovered then it is one half`() {
        val flat =
            PredictionTelemetryCalculator.probabilityAboveBase(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 100.0 * exp(0.02),
                lowerBound = 100.0 * exp(-0.02),
            )

        assertEquals(0.5, flat, 1e-9)
        assertEquals(
            "An unusable base price must fall back to one half, not divide by zero",
            0.5,
            PredictionTelemetryCalculator.probabilityAboveBase(0.0, 100.0, 110.0, 90.0),
            1e-12,
        )
    }

    // ------------------------------------------------------- 95% cone calibration

    @Test
    fun `given a hit and a breach when the cone scale adapts then a breach widens more than a hit tightens`() {
        val hit = PredictionTelemetryCalculator.adaptConeScale(1.0, inCone = true)
        val breach = PredictionTelemetryCalculator.adaptConeScale(1.0, inCone = false)

        assertTrue("A hit must tighten the cone", hit < 1.0)
        assertTrue("A breach must widen the cone", breach > 1.0)
        assertEquals(exp(-0.06 * 0.05), hit, 1e-12)
        assertEquals(exp(0.06 * 0.95), breach, 1e-12)
    }

    @Test
    fun `given 95 hits and 5 breaches when the scale adapts then it returns to its starting value`() {
        var scale = 1.0
        repeat(95) { scale = PredictionTelemetryCalculator.adaptConeScale(scale, inCone = true) }
        repeat(5) { scale = PredictionTelemetryCalculator.adaptConeScale(scale, inCone = false) }

        assertEquals(
            "The update must have zero drift at the 95% target, not at 90%",
            1.0,
            scale,
            1e-9,
        )
    }

    @Test
    fun `given extreme outcomes when the scale adapts then it stays inside its bounds`() {
        var scale = 1.0
        repeat(500) { scale = PredictionTelemetryCalculator.adaptConeScale(scale, inCone = false) }
        assertEquals(PredictionTelemetryCalculator.MAX_CONE_SCALE, scale, 1e-12)

        repeat(2000) { scale = PredictionTelemetryCalculator.adaptConeScale(scale, inCone = true) }
        assertEquals(PredictionTelemetryCalculator.MIN_CONE_SCALE, scale, 1e-12)
    }

    @Test
    fun `given past horizon returns when primed then the scale matches the empirical 95 percent width over the model width`() {
        // 38 small returns and 2 large ones: the 95th percentile is the small width.
        val returns =
            DoubleArray(40) { index ->
                if (index < 38) 0.005 * (if (index % 2 == 0) 1.0 else -1.0) else 0.05
            }

        val matching =
            PredictionTelemetryCalculator.coneScaleFromHistory(
                returns,
                modelSigma = 0.005 / PredictionTelemetryCalculator.Z_95,
            )
        val halfWidth =
            PredictionTelemetryCalculator.coneScaleFromHistory(
                returns,
                modelSigma = 0.005 / (PredictionTelemetryCalculator.Z_95 * 2.0),
            )

        assertEquals(1.0, matching ?: -1.0, 1e-12)
        assertEquals(2.0, halfWidth ?: -1.0, 1e-12)
    }

    @Test
    fun `given too little or unusable history when primed then no scale is returned`() {
        assertNull(PredictionTelemetryCalculator.coneScaleFromHistory(DoubleArray(10) { 0.01 }, 0.01))
        assertNull(PredictionTelemetryCalculator.coneScaleFromHistory(DoubleArray(40) { 0.01 }, 0.0))
        assertNull(PredictionTelemetryCalculator.coneScaleFromHistory(DoubleArray(40) { 0.0 }, 0.01))
    }

    @Test
    fun `given extreme history versus model width when primed then the scale stays inside its bounds`() {
        val wide = DoubleArray(40) { 0.20 }
        val narrow = DoubleArray(40) { 0.0001 }

        assertEquals(
            PredictionTelemetryCalculator.MAX_CONE_SCALE,
            PredictionTelemetryCalculator.coneScaleFromHistory(wide, modelSigma = 0.001) ?: -1.0,
            1e-12,
        )
        assertEquals(
            PredictionTelemetryCalculator.MIN_CONE_SCALE,
            PredictionTelemetryCalculator.coneScaleFromHistory(narrow, modelSigma = 1.0) ?: -1.0,
            1e-12,
        )
    }

    @Test
    fun `given a venue price differing from binance spot when telemetry is built then basis is non-zero and pUp shifts`() {
        val q = DoubleArray(9) { i -> 95.0 + i * 1.0 }
        val withBasis =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = q,
                venuePriceToBeat = 101.0,
                venuePriceAtT = 102.0,
            )
        val noBasis =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = q,
                venuePriceToBeat = 101.0,
            )
        // basis = 103 - 99 = 4, adjusted target = 105 - 4 = 101 vs 105
        assertTrue("basis bridge must change pUp", withBasis.pUp != noBasis.pUp)
    }

    @Test
    fun `given missing chronos quantiles when telemetry is built then lognormal fallback is flagged`() {
        val result =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = null,
            )
        assertTrue("fallback must be flagged", result.usedLognormalFallback)

        val withQ =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = DoubleArray(9) { 99.0 + it },
            )
        assertTrue("no fallback when quantiles present", !withQ.usedLognormalFallback)
    }
}
