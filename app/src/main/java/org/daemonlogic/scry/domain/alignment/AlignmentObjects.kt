package org.daemonlogic.scry.domain.alignment

import org.daemonlogic.scry.data.db.PredictionEntity

/** Wrapper objects so callers using a calculator/aligner style can reach the pure function. */
object SpotAlignmentCalculator {
    fun align(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)

    fun alignPredictionToSpot(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)
}

object AlignmentCalculator {
    fun align(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)

    fun alignPredictionToSpot(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)
}

object PredictionSpotAligner {
    fun align(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)

    fun alignPredictionToSpot(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)
}

object SpotAligner {
    fun align(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)

    fun alignPredictionToSpot(
        spotTick: SpotTick,
        oracleTick: OracleTick? = null,
        prediction: PredictionEntity,
        clockOffsetMs: Long = 0L,
        assetConfig: AssetOracleConfig? = null,
        basisStaleThresholdMs: Long? = null,
        nowMs: Long? = null,
    ): AlignedPrediction = alignPredictionToSpot(spotTick, oracleTick, prediction, clockOffsetMs, assetConfig, basisStaleThresholdMs, nowMs)
}
