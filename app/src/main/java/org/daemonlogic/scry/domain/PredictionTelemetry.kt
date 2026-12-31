package org.daemonlogic.scry.domain

import java.util.logging.Logger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln

/** Prediction-market telemetry computed for one issued forecast. */
data class PredictionTelemetry(
    val pUp: Double,
    val pDown: Double,
    val marketYesAskPrice: Double,
    val netEdge: Double,
    val oracleBasisOffsetUsd: Double,
    val gateReason: String,
    val usedLognormalFallback: Boolean = false,
)

/** Scores written on a settled prediction row. */
data class SettledTelemetry(
    val pUp: Double,
    val pDown: Double,
    val marketYesAskPrice: Double,
    val netEdge: Double,
    val brierContribution: Double,
    val logLossContribution: Double,
    val gateReason: String,
)

/**
 * Derives the prediction-market columns and the 95% cone calibration in one place.
 *
 * The event is always "the price finishes above the issue spot". The probability comes
 * from the same lognormal quantiles that build the cone. [marketYesAskPrice] is a
 * modelled baseline, not an observed venue quote: no prediction-market order book is
 * wired, so it is the risk-neutral at-the-money YES probability (0.50) plus the
 * modelled half-spread. The edge and gate reason come from [MarketEdgeEvaluator].
 * Brier and log-loss are proper scoring rules, so they are filled only when the
 * realized price is known.
 */
object PredictionTelemetryCalculator {
    /** Normal quantile for a two-sided 95% interval (1.96 sigma). */
    const val Z_95 = 1.959963984540054

    /** Realized cone hit rate the online scale update aims at. */
    const val TARGET_CONE_COVERAGE = 0.95

    /** Fewest historical horizon returns needed to prime a cone scale. */
    const val MIN_HISTORY_SAMPLES = 20

    const val MIN_CONE_SCALE = 0.25
    const val MAX_CONE_SCALE = 4.0

    /** Fee buffer applied to the binary contract edge. */
    const val FEE_BUFFER = 0.01

    /** Minimum net edge required before the gate reports TRADE. */
    const val EDGE_THRESHOLD = 0.10

    /** Modelled half-spread of the YES contract; no venue feed is wired. */
    const val YES_HALF_SPREAD = 0.02

    /**
     * Modelled YES ask baseline: risk-neutral at-the-money probability (0.50) plus the
     * modelled half-spread. This is not an observed venue ask.
     */
    const val DEFAULT_MARKET_YES_ASK = 0.5 + YES_HALF_SPREAD

    private const val COVERAGE_LEARNING_RATE = 0.06
    private const val PROBABILITY_FLOOR = 1e-4
    private const val LOSS_FLOOR = 1e-6

    /** Standard normal quantiles for levels 0.1 .. 0.9, the estimator's grid. */
    private val QUANTILE_Z =
        doubleArrayOf(
            -1.2815515655446004,
            -0.8416212335729143,
            -0.5244005127080409,
            -0.2533471031357997,
            0.0,
            0.2533471031357997,
            0.5244005127080409,
            0.8416212335729143,
            1.2815515655446004,
        )

    /** q10..q90 price levels of the lognormal forecast distribution. */
    fun quantiles(
        spot: Double,
        expectedReturn: Double,
        sigma: Double,
    ): DoubleArray = DoubleArray(QUANTILE_Z.size) { index -> spot * exp(expectedReturn + QUANTILE_Z[index] * sigma) }

    /**
     * Build every prediction-market column for a new prediction row.
     *
     * @param sigma one-sigma horizon move after the calibrated cone scale is applied
     * @param oracleReference last closed reference close, used for the USD basis
     */
    fun telemetry(
        spot: Double,
        predictedPrice: Double,
        expectedReturn: Double,
        sigma: Double,
        oracleReference: Double,
        spreadBufferUsd: Double = 0.0,
        chronosQuantiles: DoubleArray? = null,
        venuePriceToBeat: Double? = null,
        venuePriceAtT: Double? = null,
        chronosQuantileLevels: DoubleArray? = null,
    ): PredictionTelemetry {
        val safeSigma = if (sigma.isFinite() && sigma > 0.0) sigma else 1e-9
        // Price to beat is the previous-horizon close, not the live spot.
        val priceToBeat =
            if (oracleReference.isFinite() && oracleReference > 0.0) oracleReference else spot
        // Basis bridge: shift Predict.fun's venue target into Binance Spot coordinates.
        // Use the Binance price at the same moment as the venue price (oracle reference
        // at round open) so the basis can be non-zero; fall back to live spot only when
        // the reference is unavailable.
        val binanceSpotAtT =
            if (oracleReference.isFinite() && oracleReference > 0.0) oracleReference else spot
        // Venue price-to-beat / venue price-at-T are already identity-matched upstream;
        // keep them as-is (no quarantine/override). Emit a diagnostic when a valid,
        // identity-matched round drifts beyond 2% from the round anchor.
        val effectiveVenuePriceToBeat = venuePriceToBeat
        val effectiveVenuePriceAtT = venuePriceAtT
        if (effectiveVenuePriceToBeat != null && VenueAnchorGuard.isDivergent(effectiveVenuePriceToBeat, binanceSpotAtT)) {
            Logger.getLogger("PredictionTelemetry").warning(
                "VENUE_ANCHOR_DRIFT_WARN venuePriceToBeat=$effectiveVenuePriceToBeat " +
                    "anchor=$binanceSpotAtT divergencePct=${VenueAnchorGuard.divergencePercent(effectiveVenuePriceToBeat, binanceSpotAtT)}",
            )
        }
        // Default venuePriceAtT to venuePriceToBeat when the caller omits it: Predict.fun's
        // price to beat IS the venue price at round open, so the two coincide. This keeps
        // the basis bridge from silently degrading to a zero basis (and a no-op adjustment)
        // just because the issue-time venue quote was not threaded through separately.
        val resolvedVenuePriceAtT =
            effectiveVenuePriceAtT?.takeIf { it.isFinite() }
                ?: effectiveVenuePriceToBeat?.takeIf { it.isFinite() && it > 0.0 }
        val basis =
            if (resolvedVenuePriceAtT != null) {
                basis(resolvedVenuePriceAtT, binanceSpotAtT)
            } else {
                0.0
            }
        val adjustedTarget =
            if (effectiveVenuePriceToBeat != null && effectiveVenuePriceToBeat.isFinite() && effectiveVenuePriceToBeat > 0.0) {
                adjustedPriceToBeat(effectiveVenuePriceToBeat, basis)
            } else {
                priceToBeat
            }
        val usableCovariateQuantiles =
            if (
                chronosQuantiles != null &&
                chronosQuantileLevels != null &&
                chronosQuantiles.size >= 2 &&
                chronosQuantiles.size == chronosQuantileLevels.size &&
                chronosQuantiles.all { value -> value.isFinite() } &&
                chronosQuantileLevels.all { value -> value.isFinite() } &&
                (1 until chronosQuantileLevels.size).all { index ->
                    chronosQuantileLevels[index] > chronosQuantileLevels[index - 1]
                }
            ) {
                chronosQuantiles to chronosQuantileLevels
            } else {
                null
            }
        val usableQuantiles =
            chronosQuantiles?.takeIf { it.size == 9 && it.all { value -> value.isFinite() } }
        val usedFallback = usableCovariateQuantiles == null && usableQuantiles == null
        if (usedFallback) {
            Logger.getLogger("PredictionTelemetry").warning("Chronos-3 quantiles unavailable; falling back to synthetic lognormal grid")
        }
        val probabilities =
            when {
                usableCovariateQuantiles != null ->
                    QuantileProbabilityEstimator.estimate(
                        usableCovariateQuantiles.first,
                        usableCovariateQuantiles.second,
                        adjustedTarget,
                    )
                usableQuantiles != null ->
                    QuantileProbabilityEstimator.estimate(usableQuantiles, adjustedTarget)
                else ->
                    QuantileProbabilityEstimator.estimate(
                        quantiles(spot, expectedReturn, safeSigma),
                        adjustedTarget,
                    )
            }
        val pUp = probabilities.pUp.coerceIn(PROBABILITY_FLOOR, 1.0 - PROBABILITY_FLOOR)
        val pDown = 1.0 - pUp
        val marketAsk = DEFAULT_MARKET_YES_ASK
        val netEdge = abs(pUp - marketAsk) - FEE_BUFFER
        val oracleBasis =
            if (oracleReference.isFinite() && oracleReference > 0.0 && spot.isFinite()) {
                spot - oracleReference
            } else {
                0.0
            }
        val gate =
            MarketEdgeEvaluator.evaluate(
                hasSession = true,
                q50 = predictedPrice,
                priceToBeat = priceToBeat,
                pUp = pUp,
                marketYesAskPrice = marketAsk,
                spreadBuffer = spreadBufferUsd.coerceAtLeast(0.0),
                feeBuffer = FEE_BUFFER,
                oracleBasisOffsetUsd = oracleBasis,
                edgeThreshold = EDGE_THRESHOLD,
            )
        return PredictionTelemetry(
            pUp = pUp,
            pDown = pDown,
            marketYesAskPrice = marketAsk,
            netEdge = netEdge,
            oracleBasisOffsetUsd = oracleBasis,
            gateReason = gate.gateReason,
            usedLognormalFallback = usedFallback,
        )
    }

    /** Rebuilds the issue-time telemetry of a row written before these columns existed. */
    fun restoredTelemetry(
        basePrice: Double,
        predictedPrice: Double,
        upperBound: Double,
        lowerBound: Double,
        storedPUp: Double,
        storedMarketAsk: Double? = null,
        storedGateReason: String = "",
        oracleBasisOffsetUsd: Double = 0.0,
    ): PredictionTelemetry {
        val pUp =
            storedPUp.takeIf { it.isFinite() && it > 0.0 && it < 1.0 }
                ?: probabilityAboveBase(basePrice, predictedPrice, upperBound, lowerBound)
        val pDown = 1.0 - pUp
        val marketAsk = storedMarketAsk ?: DEFAULT_MARKET_YES_ASK
        val netEdge = abs(pUp - marketAsk) - FEE_BUFFER
        val gateReason =
            storedGateReason.ifBlank {
                MarketEdgeEvaluator
                    .evaluate(
                        hasSession = true,
                        q50 = predictedPrice,
                        priceToBeat = basePrice,
                        pUp = pUp,
                        marketYesAskPrice = marketAsk,
                        feeBuffer = FEE_BUFFER,
                        oracleBasisOffsetUsd = oracleBasisOffsetUsd,
                        edgeThreshold = EDGE_THRESHOLD,
                    ).gateReason
            }
        return PredictionTelemetry(
            pUp = pUp,
            pDown = pDown,
            marketYesAskPrice = marketAsk,
            netEdge = netEdge,
            oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            gateReason = gateReason,
        )
    }

    /** Scores a settled row, reconstructing missing telemetry for older rows. */
    fun settledTelemetry(
        basePrice: Double,
        predictedPrice: Double,
        upperBound: Double,
        lowerBound: Double,
        storedPUp: Double,
        realizedPrice: Double,
        realizedVenuePrice: Double = realizedPrice,
        venuePriceToBeat: Double = basePrice,
        storedMarketAsk: Double? = null,
        storedGateReason: String = "",
        oracleBasisOffsetUsd: Double = 0.0,
    ): SettledTelemetry? {
        if (!realizedPrice.isFinite() || realizedPrice <= 0.0) return null
        val restored =
            restoredTelemetry(
                basePrice = basePrice,
                predictedPrice = predictedPrice,
                upperBound = upperBound,
                lowerBound = lowerBound,
                storedPUp = storedPUp,
                storedMarketAsk = storedMarketAsk,
                storedGateReason = storedGateReason,
                oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            )
        val outcome = if (actualDirection(realizedVenuePrice, venuePriceToBeat) == "UP") 1.0 else 0.0
        return SettledTelemetry(
            pUp = restored.pUp,
            pDown = restored.pDown,
            marketYesAskPrice = restored.marketYesAskPrice,
            netEdge = restored.netEdge,
            brierContribution = brierContribution(restored.pUp, outcome),
            logLossContribution = logLossContribution(restored.pUp, outcome),
            gateReason = restored.gateReason,
        )
    }

    /** Warning-only: returns the venue price-to-beat unchanged (no quarantine/override). */
    fun quarantineVenuePriceToBeat(
        venuePriceToBeat: Double?,
        anchorPrice: Double,
    ): Double? = venuePriceToBeat

    /** True when a venue price-to-beat diverges beyond the allowed threshold from the round anchor. */
    fun isVenueAnchorDivergent(
        venuePriceToBeat: Double?,
        anchorPrice: Double,
    ): Boolean = VenueAnchorGuard.isDivergent(venuePriceToBeat, anchorPrice)

    /** Live basis in USD: venue price minus Binance Spot price at prediction time. */
    fun basis(
        venuePriceAtT: Double,
        binanceSpotAtT: Double,
    ): Double = venuePriceAtT - binanceSpotAtT

    /** Adjusted Price to Beat: shifts Predict.fun's settlement target into Binance Spot coordinates. */
    fun adjustedPriceToBeat(
        venuePriceToBeat: Double,
        basis: Double,
    ): Double = venuePriceToBeat - basis

    /** Basis bridge using the stored oracle basis offset when a live venue quote is unavailable. */
    fun adjustedPriceToBeat(
        venuePriceToBeat: Double,
        venuePriceAtT: Double,
        binanceSpotAtT: Double,
    ): Double = venuePriceToBeat - (venuePriceAtT - binanceSpotAtT)

    /**
     * Up/Down probabilities derived purely from the 9 Chronos-3 quantiles via the CDF
     * of the adjusted (basis-bridged) target. Predict.fun market ask odds are never mixed in.
     */
    fun upDownProbabilities(
        quantiles: DoubleArray,
        adjustedTarget: Double,
    ): Pair<Double, Double> {
        val result = QuantileProbabilityEstimator.estimate(quantiles, adjustedTarget)
        return result.pUp to result.pDown
    }

    /** Up/Down probabilities from the 103 sorted covariate quantile levels. */
    fun upDownProbabilities(
        quantiles: DoubleArray,
        quantileLevels: DoubleArray,
        adjustedTarget: Double,
    ): Pair<Double, Double> {
        val result = QuantileProbabilityEstimator.estimate(quantiles, quantileLevels, adjustedTarget)
        return result.pUp to result.pDown
    }

    /** Predicted direction from the model's Up probability. */
    fun predictedDirection(pUp: Double): String = if (pUp >= 0.5) "UP" else "DOWN"

    /** Actual direction from a settled venue price (or Binance close fallback). */
    fun actualDirection(
        settledVenuePrice: Double,
        venuePriceToBeat: Double,
    ): String = if (settledVenuePrice >= venuePriceToBeat) "UP" else "DOWN"

    /** Up/Down hit rate from directional hit counts. */
    fun upDownHitRate(
        directionalHits: Int,
        totalSettledDirectionalRounds: Int,
    ): Double = if (totalSettledDirectionalRounds <= 0) 0.0 else (directionalHits.toDouble() / totalSettledDirectionalRounds) * 100.0

    /** Brier score contribution for one binary outcome. */
    fun brierContribution(
        pUp: Double,
        outcome: Double,
    ): Double {
        val error = pUp - outcome
        return error * error
    }

    /** Log-loss contribution for one binary outcome, in nats. */
    fun logLossContribution(
        pUp: Double,
        outcome: Double,
    ): Double {
        val probability = if (outcome >= 0.5) pUp else 1.0 - pUp
        return -ln(probability.coerceIn(LOSS_FLOOR, 1.0 - LOSS_FLOOR))
    }

    /**
     * P(S_T > basePrice) recovered from a stored cone when pUp was never recorded.
     *
     * Legacy rows stored bounds built with a fixed 2.0 sigma cone. Their expected return
     * and sigma are read back from the bounds; the result stays inside the probability
     * floor so a missing field never becomes an infinite log-loss.
     */
    fun probabilityAboveBase(
        basePrice: Double,
        predictedPrice: Double,
        upperBound: Double,
        lowerBound: Double,
        legacySigmas: Double = 2.0,
    ): Double {
        if (!(basePrice > 0.0) || !(predictedPrice > 0.0)) return 0.5
        val expectedReturn = ln(predictedPrice / basePrice)
        var sigmaSum = 0.0
        var count = 0
        if (upperBound.isFinite() && upperBound > 0.0) {
            val sigma = (ln(upperBound / basePrice) - expectedReturn) / legacySigmas
            if (sigma.isFinite() && sigma > 0.0) {
                sigmaSum += sigma
                count++
            }
        }
        if (lowerBound.isFinite() && lowerBound > 0.0) {
            val sigma = (expectedReturn - ln(lowerBound / basePrice)) / legacySigmas
            if (sigma.isFinite() && sigma > 0.0) {
                sigmaSum += sigma
                count++
            }
        }
        val extreme = if (expectedReturn > 0.0) 1.0 - PROBABILITY_FLOOR else PROBABILITY_FLOOR
        if (count == 0) return extreme
        val sigma = sigmaSum / count
        if (sigma <= 1e-9) return extreme
        return normalCdf(expectedReturn / sigma).coerceIn(PROBABILITY_FLOOR, 1.0 - PROBABILITY_FLOOR)
    }

    /**
     * Scale that turns the model's raw 95% half-width into the empirical 95% half-width
     * of [returns]. This is the "primed" value used before the first prediction on a
     * symbol: the historical horizon sample decides the starting width, then online
     * updates keep realized coverage at 95%.
     */
    fun coneScaleFromHistory(
        returns: DoubleArray,
        modelSigma: Double,
    ): Double? {
        if (!modelSigma.isFinite() || modelSigma <= 0.0) return null
        val magnitudes = returns.map { value -> abs(value) }.filter { it.isFinite() }.sorted()
        if (magnitudes.size < MIN_HISTORY_SAMPLES) return null
        val index = (ceil(magnitudes.size * TARGET_CONE_COVERAGE).toInt() - 1).coerceIn(0, magnitudes.lastIndex)
        val halfWidth = magnitudes[index]
        if (halfWidth <= 0.0) return null
        return (halfWidth / (Z_95 * modelSigma)).coerceIn(MIN_CONE_SCALE, MAX_CONE_SCALE)
    }

    /**
     * One target-coverage update: a breach widens the cone, a hit tightens it, and the
     * multiplicative step has zero expected drift at exactly 95% coverage.
     */
    fun adaptConeScale(
        scale: Double,
        inCone: Boolean,
    ): Double {
        val current = if (scale.isFinite() && scale > 0.0) scale else 1.0
        val hit = if (inCone) 1.0 else 0.0
        val next = current * exp(COVERAGE_LEARNING_RATE * (TARGET_CONE_COVERAGE - hit))
        return next.coerceIn(MIN_CONE_SCALE, MAX_CONE_SCALE)
    }

    /** Standard normal CDF (Abramowitz-Stegun approximation). */
    private fun normalCdf(x: Double): Double {
        if (x.isNaN()) return 0.5
        val t = 1.0 / (1.0 + 0.2316419 * abs(x))
        val density = 0.3989422804014327 * exp(-0.5 * x * x)
        val tail =
            density * t *
                (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return (if (x >= 0.0) 1.0 - tail else tail).coerceIn(0.0, 1.0)
    }
}
