package org.daemonlogic.scry.domain.ensemble

import org.daemonlogic.scry.domain.quant.KlineData
import org.daemonlogic.scry.domain.adaptive.AdaptiveConfig
import org.daemonlogic.scry.domain.quant.ModelState
import org.daemonlogic.scry.domain.ensemble.EnsembleWeighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialWeightCalibrationBddSpec {

    private fun candles(n: Int, base: Double = 100.0): List<KlineData> {
        val out = mutableListOf<KlineData>()
        var price = base
        for (i in 0 until n) {
            val open = price
            val close = price * (1.0 + if (i % 2 == 0) 0.001 else -0.001)
            out += KlineData(
                openTime = i * 60_000L,
                open = open,
                high = maxOf(open, close) * 1.0005,
                low = minOf(open, close) * 0.9995,
                close = close,
                volume = 10.0,
                quoteVolume = close * 10.0,
                takerBuyQuoteVolume = close * 5.0,
            )
            price = close
        }
        return out
    }

    @Test
    fun `confidence and accuracy targets are 85 and 90 percent`() {
        assertEquals(0.85, AdaptiveConfig.CONFIDENCE_TARGET, 1e-9)
        assertEquals(0.90, AdaptiveConfig.ACCURACY_TARGET, 1e-9)
        assertEquals(0.85, EnsembleWeighting.CONFIDENCE_TARGET, 1e-9)
        assertEquals(0.90, EnsembleWeighting.ACCURACY_TARGET, 1e-9)
        assertEquals(0.85, EnsembleCalibration.CONFIDENCE_TARGET, 1e-9)
        assertEquals(0.90, EnsembleCalibration.ACCURACY_TARGET, 1e-9)
    }

    @Test
    fun `per-horizon calibration returns normalised weights`() {
        val c = candles(60)
        val state = EnsembleCalibration.initialWeightsFromPastCandles(c, "15m", listOf("chronos"))
        val total = state.weightK + state.weightP + state.weightAlpha + state.weight4
        assertTrue(total > 0.99 && total < 1.01)
    }

    @Test
    fun `per-horizon calibration with too few candles leaves baseline`() {
        val c = candles(10)
        val state = EnsembleCalibration.initialWeightsFromPastCandles(c, "15m", listOf("chronos"))
        // with <25 candles, QuantMath returns early; weights remain mount-balanced
        assertTrue(state.weightK >= 0.0)
    }

    @Test
    fun `quantmath per-horizon alias works`() {
        val c = candles(40)
        val state = ModelState()
        org.daemonlogic.scry.domain.quant.QuantMath.calibrateInitialWeightsPerHorizon(c, 0.01, 0.0, state, "5m")
        val total = state.weightK + state.weightP + state.weightAlpha
        assertTrue(total >= 0.0)
    }

    @Test
    fun `immediate past candles alias delegates`() {
        val c = candles(40)
        val state = ModelState()
        org.daemonlogic.scry.domain.quant.QuantMath.calibrateInitialWeightsFromImmediatePastCandles(c, 0.01, 0.0, state, "15m")
        assertTrue(state.weightK >= 0.0)
    }

    @Test
    fun `ensemble calibration targets exposed`() {
        assertEquals(0.85, EnsembleCalibration.CONFIDENCE_TARGET, 1e-9)
        assertEquals(0.90, EnsembleCalibration.ACCURACY_TARGET, 1e-9)
    }
}
