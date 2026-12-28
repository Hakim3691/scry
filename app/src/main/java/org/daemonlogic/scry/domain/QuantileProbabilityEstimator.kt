package org.daemonlogic.scry.domain

/**
 * Linearly interpolates [priceToBeat] across the q10..q90 levels to obtain
 * pUp = P(S_T > priceToBeat) and pDown = 1 - pUp.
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
    ): Double {
        require(quantiles.size >= levels.size) { "need 9 quantiles" }
        val q = quantiles.copyOfRange(0, levels.size)
        // Below the lowest quantile: extrapolate on the first segment, then clamp.
        if (target <= q.first()) {
            // F at q0 is 0.1; linear extrapolation below q0 keeps the slope of the
            // first segment (levels 0.1 -> 0.2), clamped to [0.0, 1.0] at the tail.
            val denom = (q[1] - q[0]).takeIf { it != 0.0 } ?: 1.0
            val extrapolated = 0.1 + (0.2 - 0.1) * ((target - q[0]) / denom)
            return extrapolated.coerceIn(0.0, 1.0)
        }
        // Above the highest quantile: extrapolate on the last segment, then clamp.
        if (target >= q.last()) {
            val span = (q.last() - q[q.size - 2]).takeIf { it > 0.0 } ?: 1.0
            val extrapolated = 0.9 + (0.9 - 0.8) * ((target - q.last()) / span)
            return extrapolated.coerceIn(0.0, 1.0)
        }
        // Find interval.
        var i = 0
        while (i < q.size - 1 && target > q[i + 1]) i++
        val qLow = q[i]
        val qHigh = q[i + 1]
        val pLow = levels[i]
        val pHigh = levels[i + 1]
        val t = if (qHigh - qLow == 0.0) 0.0 else (target - qLow) / (qHigh - qLow)
        val pLe = pLow + (pHigh - pLow) * t
        return pLe.coerceIn(0.0, 1.0)
    }

    fun estimate(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Result {
        require(quantiles.size >= levels.size) { "need 9 quantiles" }
        // F(adjustedTarget) = P(Spot_T <= adjustedTarget); pDown = F, pUp = 1 - F.
        val f = cdf(quantiles, priceToBeat)
        val pDown = f.coerceIn(0.0, 1.0)
        val pUp = (1.0 - pDown).coerceIn(0.0, 1.0)
        return Result(pUp, pDown)
    }

    fun pUp(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Double = estimate(quantiles, priceToBeat).pUp
}
