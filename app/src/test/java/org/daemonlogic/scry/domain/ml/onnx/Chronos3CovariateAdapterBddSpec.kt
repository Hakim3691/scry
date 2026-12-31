package org.daemonlogic.scry.domain.ml.onnx

import org.daemonlogic.scry.data.model.Chronos3ModelCatalog
import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.daemonlogic.scry.domain.QuantileProbabilityEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Chronos3CovariateAdapterBddSpec {
    @Test
    fun `catalog exposes the pinned covariate contract and 103 sorted levels`() {
        assertEquals("Hakim3691/scry", Chronos3ModelCatalog.REPO_ID)
        assertEquals("model-chronos3-mini-cov-v1", Chronos3ModelCatalog.RELEASE_TAG)
        assertEquals("chronos3-mini-c512-h64-cov-int8.onnx", Chronos3ModelCatalog.ASSET_NAME)
        assertEquals(54_219_796L, Chronos3ModelCatalog.ASSET_SIZE_BYTES)
        assertEquals(
            "8db2ad7143630f1635880f16ca297d4bfa1cea712d2bd83b4ed18ab69ef0524d",
            Chronos3ModelCatalog.ASSET_SHA256,
        )
        assertEquals(512, Chronos3ModelCatalog.CONTEXT_LENGTH)
        assertEquals(64, Chronos3ModelCatalog.HORIZON_LENGTH)
        assertEquals(103, Chronos3ModelCatalog.QUANTILE_COUNT)
        assertEquals(103, Chronos3ModelCatalog.QUANTILE_LEVELS.size)
        assertTrue(
            (1 until Chronos3ModelCatalog.QUANTILE_LEVELS.size).all {
                Chronos3ModelCatalog.QUANTILE_LEVELS[it] > Chronos3ModelCatalog.QUANTILE_LEVELS[it - 1]
            },
        )
        assertEquals(0.001, Chronos3ModelCatalog.QUANTILE_LEVELS.first(), 1e-12)
        assertEquals(0.999, Chronos3ModelCatalog.QUANTILE_LEVELS.last(), 1e-12)
        assertEquals(11, Chronos3ModelCatalog.LEVEL_0_1_INDEX)
        assertEquals(51, Chronos3ModelCatalog.LEVEL_0_5_INDEX)
        assertEquals(91, Chronos3ModelCatalog.LEVEL_0_9_INDEX)
        assertEquals("context", Chronos3CovariateAdapter.INPUT_CONTEXT)
        assertEquals("group_ids", Chronos3CovariateAdapter.INPUT_GROUP_IDS)
        assertEquals("future_covariates", Chronos3CovariateAdapter.INPUT_FUTURE_COVARIATES)
        assertEquals("quantile_preds", Chronos3CovariateAdapter.OUTPUT_NAME)
    }

    @Test
    fun `horizon ids map into 0 to 63 and clamp at both ends`() {
        assertEquals(0, Chronos3ModelCatalog.horizonIndex(1))
        assertEquals(4, Chronos3ModelCatalog.horizonIndex(5))
        assertEquals(14, Chronos3ModelCatalog.horizonIndex(15))
        assertEquals(29, Chronos3ModelCatalog.horizonIndex(30))
        assertEquals(59, Chronos3ModelCatalog.horizonIndex(60))
        assertEquals(63, Chronos3ModelCatalog.horizonIndex(500))
        assertEquals(0, Chronos3ModelCatalog.horizonIndex(0))
        assertEquals(4, Chronos3ModelCatalog.horizonIndex("5m"))
    }

    @Test
    fun `unknown future covariates are NaN filled and no realized future price is accepted`() {
        val covariates = Chronos3CovariateAdapter.futureCovariates()
        assertEquals(64, covariates.size)
        assertTrue(covariates.all { it.isNaN() })

        val known = Chronos3CovariateAdapter.futureCovariates(mapOf(3 to 1.5f))
        assertEquals(1.5f, known[3])
        assertTrue((known.indices - 3).all { known[it].isNaN() })

        try {
            Chronos3CovariateAdapter.futureCovariates(mapOf(64 to 1.0f))
            throw AssertionError("Out-of-range covariate step must be rejected")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `decode maps 103 levels at the active horizon index and preserves monotonic bands`() {
        val preds = Array(1) { Array(103) { q -> FloatArray(64) { step -> 100f + q * 0.05f + step * 0.01f } } }
        // Cross the q10/q50/q90 bands at step 4 to prove running-max repair works.
        preds[0][51][4] = 10f
        preds[0][91][4] = 5f

        val forecast = Chronos3CovariateAdapter.decode(preds, 60)

        assertEquals("chronos", forecast.modelId)
        assertEquals(60, forecast.median.size)
        assertEquals(103, forecast.quantileLevels.size)
        assertEquals(103, forecast.covariateQuantiles.size)
        val atFiveMinutes = Chronos3CovariateAdapter.quantilesAtHorizon(preds, 5)
        assertEquals(103, atFiveMinutes.size)
        assertEquals(100.0 + 11 * 0.05 + 4 * 0.01, atFiveMinutes[11], 1e-3)
        assertTrue((1 until atFiveMinutes.size).all { atFiveMinutes[it] >= atFiveMinutes[it - 1] })
        assertTrue(forecast.lower[4] <= forecast.median[4])
        assertTrue(forecast.median[4] <= forecast.upper[4])
    }

    @Test
    fun `telemetry uses the 103 covariate levels through the basis bridge and cdf`() {
        val levels = Chronos3ModelCatalog.QUANTILE_LEVELS
        val quantiles = DoubleArray(103) { index -> 80.0 + levels[index] * 40.0 }
        val target = 100.0
        val directCdf = QuantileProbabilityEstimator.cdf(quantiles, levels, target)
        assertEquals(0.5, directCdf, 1e-9)

        val telemetry =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = quantiles,
                chronosQuantileLevels = levels,
                venuePriceToBeat = 102.0,
                venuePriceAtT = 101.0,
            )

        assertFalse(telemetry.usedLognormalFallback)
        // basis = 1.0 -> adjusted target = 101.0 -> CDF = 0.525 -> pUp = 0.475
        assertEquals(1.0 - QuantileProbabilityEstimator.cdf(quantiles, levels, 101.0), telemetry.pUp, 1e-9)
    }

    @Test
    fun `missing or malformed covariate quantiles raise the explicit fallback flag`() {
        val levels = Chronos3ModelCatalog.QUANTILE_LEVELS
        val missing =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = null,
                chronosQuantileLevels = null,
            )
        assertTrue(missing.usedLognormalFallback)

        val mismatch =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 100.0,
                chronosQuantiles = DoubleArray(103) { 100.0 + it },
                chronosQuantileLevels = levels.copyOf(50),
            )
        assertTrue(mismatch.usedLognormalFallback)
    }

    @Test
    fun `non-finite covariate output is refused`() {
        val preds = Array(1) { Array(103) { q -> FloatArray(64) { 100f + q } } }
        preds[0][51][4] = Float.NaN
        try {
            Chronos3CovariateAdapter.decode(preds, 10)
            throw AssertionError("Non-finite quantile must be refused")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("not finite"))
        }
    }
}
