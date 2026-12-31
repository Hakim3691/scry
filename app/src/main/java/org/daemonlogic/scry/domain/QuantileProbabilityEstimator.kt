package org.daemonlogic.scry.domain

/**
 * Linearly interpolates [priceToBeat] across sorted quantile levels to obtain
 * pUp = P(S_T > priceToBeat) and pDown = 1 - pUp.
 *
 * The default overloads use the legacy 9-level grid `0.1 .. 0.9`. The covariate
 * Chronos-3 graph supplies all 103 sorted levels explicitly.
 */
object QuantileProbabilityEstimator {
    private val levels = doubleArrayOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9)

    data class Result(
        val pUp: Double,
        val pDown: Double,
    )

    /**
     * Empirical CDF F(target) = P(Spot_T <= target) from the 9 Chronos-3 quantiles
     * `[0.1 .. 0.9]` using piecewise linear interpolation, clamped to `[0.0, 1.0]`
     * at the tails (extrapolation beyond the outer quantiles is clamped).
     */
    fun cdf(
        quantiles: DoubleArray,
        target: Double,
    ): Double = cdf(quantiles, levels, target)

    /**
     * Empirical CDF over arbitrary sorted [levels] (for example the 103 sorted
     * Chronos-3 covariate levels). [quantiles] and [levels] must have equal size.
     */
    fun cdf(
        quantiles: DoubleArray,
        quantileLevels: DoubleArray,
        target: Double,
    ): Double {
        require(quantiles.size >= 2) { "need at least 2 quantiles" }
        require(quantiles.size == quantileLevels.size) {
            "quartile/level size mismatch: ${quantiles.size} vs ${quantileLevels.size}"
        }
        require((1 until quantileLevels.size).all { quantileLevels[it] > quantileLevels[it - 1] }) {
            "levels must be ascending"
        }
        require(quantiles.all { it.isFinite() } && target.isFinite()) { "quantiles and target must be finite" }

        val firstLevel = quantileLevels.first()
        val secondLevel = quantileLevels[1]
        val lastLevel = quantileLevels.last()
        val secondLastLevel = quantileLevels[quantileLevels.size - 2]

        // Below the lowest quantile: extrapolate on the first segment, then clamp.
        if (target <= quantiles.first()) {
            val denom = (quantiles[1] - quantiles[0]).takeIf { it != 0.0 } ?: 1.0
            val extrapolated = firstLevel + (secondLevel - firstLevel) * ((target - quantiles[0]) / denom)
            return extrapolated.coerceIn(0.0, 1.0)
        }
        // Above the highest quantile: extrapolate on the last segment, then clamp.
        if (target >= quantiles.last()) {
            val span = (quantiles.last() - quantiles[quantiles.size - 2]).takeIf { it > 0.0 } ?: 1.0
            val extrapolated = lastLevel + (lastLevel - secondLastLevel) * ((target - quantiles.last()) / span)
            return extrapolated.coerceIn(0.0, 1.0)
        }
        // Find interval.
        var i = 0
        while (i < quantiles.size - 1 && target > quantiles[i + 1]) i++
        val qLow = quantiles[i]
        val qHigh = quantiles[i + 1]
        val pLow = quantileLevels[i]
        val pHigh = quantileLevels[i + 1]
        val t = if (qHigh - qLow == 0.0) 0.0 else (target - qLow) / (qHigh - qLow)
        val pLe = pLow + (pHigh - pLow) * t
        return pLe.coerceIn(0.0, 1.0)
    }

    fun estimate(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Result = estimate(quantiles, levels, priceToBeat)

    fun estimate(
        quantiles: DoubleArray,
        quantileLevels: DoubleArray,
        priceToBeat: Double,
    ): Result {
        // F(adjustedTarget) = P(Spot_T <= adjustedTarget); pDown = F, pUp = 1 - F.
        val f = cdf(quantiles, quantileLevels, priceToBeat)
        val pDown = f.coerceIn(0.0, 1.0)
        val pUp = (1.0 - pDown).coerceIn(0.0, 1.0)
        return Result(pUp, pDown)
    }

    fun pUp(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Double = estimate(quantiles, priceToBeat).pUp

    fun pUp(
        quantiles: DoubleArray,
        quantileLevels: DoubleArray,
        priceToBeat: Double,
    ): Double = estimate(quantiles, quantileLevels, priceToBeat).pUp
}
