package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.alignment.AlignedPrediction as AlignedImpl
import org.daemonlogic.scry.domain.alignment.AssetOracleConfig as AssetOracleConfigImpl
import org.daemonlogic.scry.domain.alignment.OracleSource as OracleSourceImpl
import org.daemonlogic.scry.domain.alignment.OracleTick as OracleTickImpl
import org.daemonlogic.scry.domain.alignment.SpotTick as SpotTickImpl
import org.daemonlogic.scry.domain.alignment.alignPredictionToSpot as alignImpl

typealias AlignedPrediction = AlignedImpl
typealias AlignedSpotState = org.daemonlogic.scry.domain.alignment.AlignedSpotState

typealias SpotTick = SpotTickImpl
typealias OracleTick = OracleTickImpl
typealias AssetOracleConfig = AssetOracleConfigImpl
typealias OracleSource = OracleSourceImpl
typealias BasisProvenance = org.daemonlogic.scry.domain.alignment.BasisProvenance

typealias AssetOracleRegistry = org.daemonlogic.scry.domain.alignment.AssetOracleRegistry

fun alignPredictionToSpot(
    spotTick: SpotTick,
    oracleTick: OracleTick? = null,
    prediction: PredictionEntity,
    clockOffsetMs: Long = 0L,
    assetConfig: AssetOracleConfig? = null,
    basisStaleThresholdMs: Long? = null,
    nowMs: Long? = null,
    enableFuturesIndexException: Boolean = false,
    futuresIndexPriceUsd: Double? = null,
    frozenAtMs: Long? = null,
): AlignedPrediction =
    alignImpl(
        spotTick,
        oracleTick,
        prediction,
        clockOffsetMs,
        assetConfig,
        basisStaleThresholdMs,
        nowMs,
        enableFuturesIndexException,
        futuresIndexPriceUsd,
        frozenAtMs,
    )

fun alignPredictionToSpot(
    spotPriceUsd: Double,
    oraclePriceUsd: Double?,
    prediction: PredictionEntity,
    oracleUpdatedAtMs: Long? = null,
    clockOffsetMs: Long = 0L,
    basisStaleThresholdMs: Long = 60_000L,
    assetConfig: AssetOracleConfig? = null,
    spotTimestampMs: Long = 0L,
    enableFuturesIndexException: Boolean = false,
    futuresIndexPriceUsd: Double? = null,
    frozenAtMs: Long? = null,
): AlignedPrediction =
    alignImpl(
        spotPriceUsd,
        oraclePriceUsd,
        prediction,
        oracleUpdatedAtMs,
        clockOffsetMs,
        basisStaleThresholdMs,
        assetConfig,
        spotTimestampMs,
        enableFuturesIndexException,
        futuresIndexPriceUsd,
        frozenAtMs,
    )
