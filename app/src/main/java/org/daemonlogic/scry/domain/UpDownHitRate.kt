package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity

/**
 * Up/Down (directional) hit-rate tracking for the Up/Down decision panel.
 *
 * Predicted direction comes from the model's Up probability (`pUp >= 0.5` -> UP).
 * Actual direction uses the settled venue price when available, falling back to
 * the realized Binance Spot close against the price-to-beat threshold.
 */
object UpDownHitRate {
    fun settledDenominator(predictions: List<PredictionEntity>): Int = predictions.count { it.settled }

    fun sharedSettledDenominator(predictions: List<PredictionEntity>): Int = settledDenominator(predictions)

    fun settledRowCount(predictions: List<PredictionEntity>): Int = settledDenominator(predictions)

    data class Result(
        val hits: Int,
        val total: Int,
        val rate: Double,
        /** Settled rounds that fell back to Binance Spot (no venue price to beat). */
        val fallbackHits: Int = 0,
        val fallbackTotal: Int = 0,
        val fallbackRate: Double = 0.0,
    )

    fun calculate(
        predictions: List<PredictionEntity>,
    ): Result {
        var hits = 0
        var total = 0
        var fallbackHits = 0
        var fallbackTotal = 0
        for (row in predictions) {
            if (!row.settled) continue
            val predictedUp = row.pUp >= 0.5
            val realized = row.realizedPrice ?: 0.0
            val isFallback = row.venuePriceToBeat == null
            val threshold = row.venuePriceToBeat ?: row.basePrice
            val actualUp = realized >= threshold
            // Shared settled-row denominator: fallback rounds count toward the
            // same denominator as venue rounds (directional metric).
            total++
            if (predictedUp == actualUp) hits++
            if (isFallback) {
                fallbackTotal++
                if (predictedUp == actualUp) fallbackHits++
            }
        }
        val rate = if (total <= 0) 0.0 else (hits.toDouble() / total) * 100.0
        val fallbackRate = if (fallbackTotal <= 0) 0.0 else (fallbackHits.toDouble() / fallbackTotal) * 100.0
        return Result(hits, total, rate, fallbackHits, fallbackTotal, fallbackRate)
    }

    fun calculate(
        directionalHits: Int,
        totalSettledDirectionalRounds: Int,
    ): Result {
        val rate = if (totalSettledDirectionalRounds <= 0) 0.0 else (directionalHits.toDouble() / totalSettledDirectionalRounds) * 100.0
        return Result(directionalHits, totalSettledDirectionalRounds, rate)
    }

    fun format(result: Result): String = if (result.total <= 0) "Hit: -- (0/0)" else "Hit: ${String.format(java.util.Locale.US, "%.1f", result.rate)}% (${result.hits}/${result.total})"
}

/** Shared settled-row denominator used by both hit-rate metrics. */
fun sharedSettledDenominator(predictions: List<PredictionEntity>): Int = predictions.count { it.settled }

fun settledDenominator(predictions: List<PredictionEntity>): Int = sharedSettledDenominator(predictions)

fun settledRowCount(predictions: List<PredictionEntity>): Int = sharedSettledDenominator(predictions)

/** Alias kept for callers that name the metric directionally. */
object DirectionalHitRate {
    fun calculate(predictions: List<PredictionEntity>) = UpDownHitRate.calculate(predictions)

    fun calculate(
        directionalHits: Int,
        totalSettledDirectionalRounds: Int,
    ) = UpDownHitRate.calculate(directionalHits, totalSettledDirectionalRounds)

    fun format(result: UpDownHitRate.Result) = UpDownHitRate.format(result)
}

/** Alias kept for callers that name the calculator explicitly. */
object UpDownHitRateCalculator {
    fun calculate(predictions: List<PredictionEntity>) = UpDownHitRate.calculate(predictions)

    fun calculate(
        directionalHits: Int,
        totalSettledDirectionalRounds: Int,
    ) = UpDownHitRate.calculate(directionalHits, totalSettledDirectionalRounds)

    fun format(result: UpDownHitRate.Result) = UpDownHitRate.format(result)
}
