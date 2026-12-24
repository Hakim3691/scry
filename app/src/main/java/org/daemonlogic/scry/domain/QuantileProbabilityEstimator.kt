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

    fun estimate(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Result {
        require(quantiles.size >= levels.size) { "need 9 quantiles" }
        val q = quantiles.copyOfRange(0, levels.size)
        // Tail decay outside bounds.
        if (priceToBeat <= q.first()) {
            val span = (q[1] - q[0]).takeIf { it > 0 } ?: 1.0
            val decay = ((q[0] - priceToBeat) / span).coerceAtLeast(0.0)
            val p = (1.0 - 0.1 * decay).coerceIn(0.9, 1.0)
            return Result(p, 1.0 - p)
        }
        if (priceToBeat >= q.last()) {
            val span = (q.last() - q[q.size - 2]).takeIf { it > 0 } ?: 1.0
            val decay = ((priceToBeat - q.last()) / span).coerceAtLeast(0.0)
            val p = (0.1 - 0.1 * decay).coerceIn(0.0, 0.1)
            return Result(p, 1.0 - p)
        }
        // Find interval.
        var i = 0
        while (i < q.size - 1 && priceToBeat > q[i + 1]) i++
        val qLow = q[i]
        val qHigh = q[i + 1]
        val pLow = levels[i]
        val pHigh = levels[i + 1]
        val t = if (qHigh - qLow == 0.0) 0.0 else (priceToBeat - qLow) / (qHigh - qLow)
        // Probability that price <= priceToBeat increases with quantile level; pUp is tail.
        val pLe = pLow + (pHigh - pLow) * t
        val pUp = (1.0 - pLe).coerceIn(0.0, 1.0)
        return Result(pUp, 1.0 - pUp)
    }

    fun pUp(
        quantiles: DoubleArray,
        priceToBeat: Double,
    ): Double = estimate(quantiles, priceToBeat).pUp
}
