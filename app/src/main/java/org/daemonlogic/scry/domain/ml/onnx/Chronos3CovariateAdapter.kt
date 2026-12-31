package org.daemonlogic.scry.domain.ml.onnx

import org.daemonlogic.scry.data.model.Chronos3ModelCatalog

/**
 * Tensor adapter for the published covariate Chronos-3 Mini ONNX graph.
 *
 * Inputs:
 * - `context` [1, 512]
 * - `group_ids` [1]
 * - `future_covariates` [1, 64]
 *
 * Output: `quantile_preds` [1, 103, 64]. The 103 channels follow
 * [Chronos3ModelCatalog.QUANTILE_LEVELS] in ascending order.
 */
object Chronos3CovariateAdapter {
    const val CONTEXT_LENGTH = Chronos3ModelCatalog.CONTEXT_LENGTH
    const val HORIZON_LENGTH = Chronos3ModelCatalog.HORIZON_LENGTH
    const val QUANTILE_COUNT = Chronos3ModelCatalog.QUANTILE_COUNT
    const val INPUT_CONTEXT = Chronos3ModelCatalog.INPUT_CONTEXT
    const val INPUT_GROUP_IDS = Chronos3ModelCatalog.INPUT_GROUP_IDS
    const val INPUT_FUTURE_COVARIATES = Chronos3ModelCatalog.INPUT_FUTURE_COVARIATES
    const val OUTPUT_NAME = Chronos3ModelCatalog.OUTPUT_QUANTILE_PREDS

    data class Prepared(
        val context: FloatArray,
        val groupIds: LongArray,
        val futureCovariates: FloatArray,
    )

    /** Prepare a batch-1 inference request from observed closes. */
    fun prepare(closes: DoubleArray): Prepared =
        Prepared(
            context = Chronos3Adapter.prepare(closes).context,
            groupIds = longArrayOf(0L),
            futureCovariates = futureCovariates(),
        )

    /**
     * Build the `[HORIZON_LENGTH]` future-covariate window.
     *
     * Unknown steps are explicitly NaN-filled. On device no future realized
     * price is passed here, so realized future values can never leak into the
     * forecast. Only explicitly supplied exogenous steps are populated.
     */
    fun futureCovariates(
        known: Map<Int, Float> = emptyMap(),
        horizon: Int = HORIZON_LENGTH,
    ): FloatArray {
        val out = FloatArray(horizon) { Float.NaN }
        for ((step, value) in known) {
            require(step in 0 until horizon) { "Future covariate step $step is outside 0..${horizon - 1}" }
            require(value.isFinite()) { "Future covariate step $step must be finite" }
            out[step] = value
        }
        return out
    }

    /** Active horizon step index (1m -> 0, 5m -> 4, 15m -> 14, 30m -> 29, 1h -> 59). */
    fun horizonIndexForMinutes(minutes: Int): Int = Chronos3ModelCatalog.horizonIndex(minutes)

    /**
     * Read the 103 sorted quantile levels at the active horizon [minutes],
     * repairing INT8 band crossings with a running maximum.
     */
    fun quantilesAtHorizon(
        quantilePreds: Array<Array<FloatArray>>,
        minutes: Int,
    ): DoubleArray {
        require(quantilePreds.isNotEmpty()) { "Chronos output has no batch" }
        val rows = quantilePreds[0]
        require(rows.size >= QUANTILE_COUNT) {
            "Chronos covariate output has ${rows.size} quantiles, expected $QUANTILE_COUNT"
        }
        val step = Chronos3ModelCatalog.horizonIndex(minutes)
        require(rows[0].size > step) {
            "Chronos output covers ${rows[0].size} steps, need step $step"
        }
        val out = DoubleArray(QUANTILE_COUNT)
        var running = Double.NEGATIVE_INFINITY
        for (q in 0 until QUANTILE_COUNT) {
            val value = rows[q][step]
            require(value.isFinite()) { "Chronos quantile $q at step $step is not finite" }
            running = maxOf(running, value.toDouble())
            out[q] = running
        }
        return out
    }

    /**
     * Decode `quantile_preds` [1, 103, 64] into a [TsfmForecast].
     *
     * The forecast keeps the 9 standard bands for older callers and the full
     * 103-level covariate grid for telemetry CDF integration.
     */
    fun decode(
        quantilePreds: Array<Array<FloatArray>>,
        steps: Int,
    ): TsfmForecast {
        require(quantilePreds.isNotEmpty()) { "Chronos output has no batch" }
        val rows = quantilePreds[0]
        require(rows.size >= QUANTILE_COUNT) {
            "Chronos covariate output has ${rows.size} quantiles, expected $QUANTILE_COUNT"
        }
        val horizon = steps.coerceIn(1, HORIZON_LENGTH)
        require(rows[Chronos3ModelCatalog.LEVEL_0_5_INDEX].size >= horizon) {
            "Chronos output covers ${rows[Chronos3ModelCatalog.LEVEL_0_5_INDEX].size} steps, need $horizon"
        }

        val allBands = Array(QUANTILE_COUNT) { DoubleArray(horizon) }
        val standardBands = Array(Chronos3ModelCatalog.STANDARD_LEVELS.size) { DoubleArray(horizon) }
        for (step in 0 until horizon) {
            var running = Double.NEGATIVE_INFINITY
            for (q in 0 until QUANTILE_COUNT) {
                val value = rows[q][step]
                require(value.isFinite()) { "Chronos quantile $q at step $step is not finite" }
                running = maxOf(running, value.toDouble())
                allBands[q][step] = running
            }
            for (index in Chronos3ModelCatalog.STANDARD_LEVEL_INDICES.indices) {
                standardBands[index][step] = allBands[Chronos3ModelCatalog.STANDARD_LEVEL_INDICES[index]][step]
            }
        }

        return TsfmForecast(
            modelId = Chronos3ModelCatalog.MODEL_ID,
            median = standardBands[4],
            lower = standardBands[0],
            upper = standardBands[8],
            quantiles = standardBands,
            quantileLevels = Chronos3ModelCatalog.QUANTILE_LEVELS.copyOf(),
            covariateQuantiles = allBands,
        )
    }
}
