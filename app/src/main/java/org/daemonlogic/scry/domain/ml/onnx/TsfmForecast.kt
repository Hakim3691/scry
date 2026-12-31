package org.daemonlogic.scry.domain.ml.onnx

import kotlin.math.ln

/**
 * Price-space forecast from a mounted TSFM. One element per 1-minute step from
 * the last observed close; [lower] and [upper] are the model's q10/q90 bands.
 */
data class TsfmForecast(
    val modelId: String,
    val median: DoubleArray,
    val lower: DoubleArray,
    val upper: DoubleArray,
    /** Standard 9 bands (0.1 .. 0.9), one array per forecast step. */
    val quantiles: Array<DoubleArray> = emptyArray(),
    val generatedAt: Long = System.currentTimeMillis(),
    /** Sorted quantile levels for [covariateQuantiles] (103 for the covariate model). */
    val quantileLevels: DoubleArray = DoubleArray(0),
    /** Full covariate quantile grid: `[level][step]`, 103 levels. */
    val covariateQuantiles: Array<DoubleArray> = emptyArray(),
) {
    /** Quantile levels to pair with [horizonQuantiles] when the 103-level grid is present. */
    fun horizonQuantileLevels(minutes: Int): DoubleArray? =
        if (
            covariateQuantiles.isNotEmpty() &&
            quantileLevels.isNotEmpty() &&
            covariateQuantiles.size == quantileLevels.size
        ) {
            quantileLevels
        } else {
            null
        }

    /**
     * Quantiles at the active horizon index: 103 levels for the covariate model,
     * or the legacy 9 levels when only [quantiles] is present.
     */
    fun horizonQuantiles(minutes: Int): DoubleArray? {
        if (
            covariateQuantiles.isNotEmpty() &&
            quantileLevels.isNotEmpty() &&
            covariateQuantiles.size == quantileLevels.size
        ) {
            val lastIndex = covariateQuantiles.firstOrNull()?.lastIndex ?: -1
            if (lastIndex < 0) return null
            val index = (minutes - 1).coerceIn(0, lastIndex)
            return DoubleArray(quantileLevels.size) { q ->
                covariateQuantiles[q].getOrNull(index) ?: Double.NaN
            }.takeIf { values -> values.all { it.isFinite() } }
        }
        if (quantiles.isEmpty()) return null
        val lastIndex = quantiles.firstOrNull()?.lastIndex ?: -1
        if (lastIndex < 0) return null
        val index = (minutes - 1).coerceIn(0, lastIndex)
        return DoubleArray(quantiles.size) { q ->
            quantiles[q].getOrNull(index) ?: Double.NaN
        }.takeIf { values -> values.all { it.isFinite() } }
    }

    /**
     * Log drift per minute implied by the median at [minutes] ahead, or null
     * when the forecast cannot be compared with [spot].
     */
    fun driftPerMinute(
        spot: Double,
        minutes: Int,
    ): Double? {
        if (spot <= 0.0 || minutes <= 0 || median.isEmpty()) return null
        val price = median[(minutes - 1).coerceAtMost(median.lastIndex)]
        if (!price.isFinite() || price <= 0.0) return null
        return ln(price / spot) / minutes
    }
}
