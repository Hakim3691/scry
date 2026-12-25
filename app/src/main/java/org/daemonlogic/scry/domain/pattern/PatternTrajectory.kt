package org.daemonlogic.scry.domain.pattern

import org.daemonlogic.scry.domain.ensemble.EnsembleWeighting
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecast
import org.daemonlogic.scry.domain.quant.ModelState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * W4's probability for the candles that have not printed yet (C-73).
 *
 * Why this exists
 * ---------------
 * `patternForecastFor` reads one number off W4: the median at the horizon's last
 * minute. That cannot answer "will the confirmation candle close above the first candle's
 * midpoint", which is the question a *forming* formation asks. The forecast path already
 * carries what is needed — one median per minute, with P10/P90 around it — and the pattern
 * layer was throwing it away.
 *
 * What this does
 * --------------
 * For each slot the formation still needs, it reads the model's own predicted close for that
 * candle, compares it with the model's predicted close for the previous candle, and asks how
 * likely a move of that size in that direction is under the model's own band. The band is
 * that model's dispersion, so a model that is unsure cannot claim a slot confidently.
 *
 * Rules
 * -----
 * - Only W4 (Chronos-3) produces candle trajectories. W1-W3 are drift legs with no path,
 *   so they stay out of this reading rather than being fabricated into it.
 * - W4 must cover every remaining candle to score them; a short forecast is absent, not
 *   zero.
 * - [Result.agreement] stays null because only one model answers.
 * - [Result.weightHealth] reports whether W4 holds a real share; an uncalibrated ensemble
 *   still scores, but the composite damps it.
 *
 * Spec Ref: §16 Model Strategy, C-73
 */
object PatternTrajectory {
    /** A band narrower than this is not a real opinion; it must not divide by ~0. */
    const val MIN_SCALE = 0.0002

    /** Lowest per-slot probability fed into the geometric mean (log-safety). */
    private const val PROBABILITY_FLOOR = 1e-6

    /** Held at zero when a model answered but the ensemble has no calibrated share. */
    private const val NOMINAL_SHARE = 0.10

    data class Result(
        /** Blended probability that the remaining slots complete, or null. */
        val probability: Double?,
        /** Always null now that W4 is the only trajectory model. */
        val agreement: Double?,
        /** Age of the contributing forecast, or null when none answered. */
        val stalenessMs: Long?,
        /** W4 share against the nominal mounted share, in [0, 1]. */
        val weightHealth: Double?,
        /** `chronos` or empty. */
        val provider: String,
    ) {
        companion object {
            val NONE = Result(null, null, null, null, "")
        }
    }

    /**
     * Score the slots [stage] has not completed yet.
     *
     * @param forecasts W4 forecasts, keyed by [EnsembleWeighting.CHRONOS_ID]
     * @param state the learned ensemble shares for this symbol
     * @param spot live price, the reference for the first predicted candle
     */
    fun assess(
        forecasts: Map<String, TsfmForecast>,
        state: ModelState,
        horizon: PatternHorizon,
        stage: PatternStage,
        nowMs: Long,
        spot: Double,
    ): Result {
        if (stage.remainingSlots <= 0) return Result.NONE
        if (spot <= 0.0) return Result.NONE

        val forecast = forecasts[EnsembleWeighting.CHRONOS_ID] ?: return Result.NONE
        val required = stage.totalSlots * horizon.minutes
        // A forecast that does not reach the last slot cannot score it, so it abstains.
        if (forecast.median.size < required) return Result.NONE
        if (forecast.lower.size < required || forecast.upper.size < required) return Result.NONE

        var logSum = 0.0
        var slots = 0
        for (slot in stage.completedSlots until stage.totalSlots) {
            val bar = slot + 1
            val index = bar * horizon.minutes - 1
            val previousIndex = (bar - 1) * horizon.minutes - 1
            val predicted = forecast.median[index]
            val previous = if (previousIndex >= 0) forecast.median[previousIndex] else spot
            if (!predicted.isFinite() || !previous.isFinite() || previous <= 0.0) return Result.NONE

            val move = (predicted - previous) / previous
            val halfBand = (forecast.upper[index] - forecast.lower[index]) / 2.0 / spot
            val scale = max(halfBand, MIN_SCALE)

            val probability =
                when (stage.expectationAt(slot)) {
                    SlotDirection.UP -> sigmoid(move / scale)
                    SlotDirection.DOWN -> 1.0 - sigmoid(move / scale)
                    SlotDirection.NEUTRAL -> 1.0 - (abs(move) / (2.0 * scale)).coerceIn(0.0, 1.0)
                }
            logSum += ln(probability.coerceIn(PROBABILITY_FLOOR, 1.0))
            slots++
        }
        if (slots == 0) return Result.NONE

        val probability = exp(logSum / slots).coerceIn(0.0, 1.0)
        val health = (max(0.0, state.weight4) / NOMINAL_SHARE).coerceIn(0.0, 1.0)
        return Result(
            probability = probability,
            agreement = null,
            stalenessMs = (nowMs - forecast.generatedAt).coerceAtLeast(0L),
            weightHealth = health,
            provider = EnsembleWeighting.CHRONOS_ID,
        )
    }

    /** Logistic response: a move the size of the model's own band is a coin flip. */
    private fun sigmoid(value: Double): Double = 1.0 / (1.0 + exp(-value))
}
