package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity

/**
 * Up/Down (directional) hit-rate tracking for the Up/Down decision panel.
 *
 * Predicted direction comes from the model's Up probability (`pUp >= 0.5` -> UP).
 * Actual direction uses the canonical settlement anchor: venue resolved final against
 * `venuePriceToBeat` for venue-backed rounds, and Binance spot against `basePrice`
 * only for fallback rounds. The headline counter is the Predict.fun UpDownHitRate:
 * rounds with no venue `venuePriceToBeat` (Binance-fallback rounds) are reported only
 * as diagnostics and stay out of the predictor hit-rate numerator and denominator.
 */
object UpDownHitRate {
    fun settledDenominator(predictions: List<PredictionEntity>): Int = predictions.count { it.settled && (it.realizedPrice ?: 0.0) > 0.0 }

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
        /** Settled rows skipped because realizedPrice was null or non-positive. */
        val invalidTotal: Int = 0,
        val unpricedTotal: Int = 0,
    )

    fun calculate(
        predictions: List<PredictionEntity>,
    ): Result {
        var hits = 0
        var total = 0
        var fallbackHits = 0
        var fallbackTotal = 0
        var invalidTotal = 0
        for (row in predictions) {
            if (!row.settled) continue
            val realized = row.realizedPrice
            if (realized == null || realized <= 0.0) {
                invalidTotal++
                continue
            }
            val predictedUp = row.pUp >= 0.5
            val isFallback = row.venuePriceToBeat == null
            // Grade with the same canonical settlement anchor used by cone and scoring.
            val anchor = resolveSettlementAnchor(row)
            val actualUp = anchor.isUp(realized)
            if (isFallback) {
                // Binance-fallback round: diagnostic only, excluded from the
                // Predict.fun UpDownHitRate counter.
                fallbackTotal++
                if (predictedUp == actualUp) fallbackHits++
                continue
            }
            total++
            if (predictedUp == actualUp) hits++
        }
        val invalidCount = invalidTotal
        val rate = if (total <= 0) 0.0 else (hits.toDouble() / total) * 100.0
        val fallbackRate = if (fallbackTotal <= 0) 0.0 else (fallbackHits.toDouble() / fallbackTotal) * 100.0
        return Result(hits, total, rate, fallbackHits, fallbackTotal, fallbackRate, invalidCount, invalidCount)
    }

    fun calculate(
        directionalHits: Int,
        totalSettledDirectionalRounds: Int,
    ): Result {
        val rate = if (totalSettledDirectionalRounds <= 0) 0.0 else (directionalHits.toDouble() / totalSettledDirectionalRounds) * 100.0
        return Result(directionalHits, totalSettledDirectionalRounds, rate)
    }

    fun format(result: Result): String = if (result.total <= 0) "Dir: -- (0/0)" else "Dir: ${String.format(java.util.Locale.US, "%.1f", result.rate)}% (${result.hits}/${result.total})"
}

/** Shared settled-row denominator used by both hit-rate metrics. */
fun sharedSettledDenominator(predictions: List<PredictionEntity>): Int = predictions.count { it.settled && (it.realizedPrice ?: 0.0) > 0.0 }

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
