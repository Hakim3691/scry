package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity

/** Immutable snapshot of a settled prediction round used by historical mode. */
data class SettlementSnapshot(
    /** Row identity of the frozen settled row this snapshot was built from. */
    val rowId: String = "",
    val symbol: String = "",
    val horizonId: String = "",
    val settled: Boolean = true,
    val inCone: Boolean? = null,
    val errorPct: Double? = null,
    val marketDownAskPrice: Double? = null,
    val openPrice: Double? = null,
    val oraclePrice: Double? = null,
    val openOraclePrice: Double? = null,
    val priceToBeat: Double? = null,
    val basePrice: Double? = null,
    val realizedPrice: Double? = null,
    val predictedPrice: Double? = null,
    val pUp: Double = 0.0,
    val pDown: Double = 0.0,
    val marketUpOdds: Double? = null,
    val marketDownOdds: Double? = null,
    val marketImpliedUpProb: Double? = null,
    val marketImpliedDownProb: Double? = null,
    val marketYesAskPrice: Double? = null,
    val basisOffset: Double? = null,
    val oracleBasisOffsetUsd: Double? = null,
    val venuePriceToBeat: Double? = null,
    val netEdge: Double = 0.0,
    val brier: Double? = null,
    val brierContribution: Double? = null,
    val logLoss: Double? = null,
    val logLossContribution: Double? = null,
    val settlementTimestamp: Long = 0L,
    val settledAt: Long = 0L,
    /**
     * Instant used as the frozen staleness reference while historical lock is active.
     * Zero means the fallback settlement timestamp is used.
     */
    val snapshotCapturedAtMs: Long = 0L,
)

/** Frozen clock for historical-lock alignment/staleness (never an advancing clock). */
fun SettlementSnapshot.freezeReferenceMs(): Long =
    listOf(snapshotCapturedAtMs, settlementTimestamp, settledAt)
        .firstOrNull { it > 0L } ?: 0L

/**
 * Build a snapshot from a settled prediction row.
 *
 * Market odds come only from an actual observed quote stored on the row. If the round
 * has no observed quote, every market odds field stays null; a synthetic baseline is
 * never substituted.
 */
fun PredictionEntity.toSettlementSnapshot(): SettlementSnapshot {
    val (observedUp, observedDown) = resolveObservedMarketOdds(marketYesAskPrice, marketDownAskPrice)
    return SettlementSnapshot(
        rowId = id,
        symbol = symbol,
        horizonId = horizonId,
        settled = settled,
        inCone = inCone,
        errorPct = errorPct,
        marketDownAskPrice = observedDown,
        openPrice = basePrice,
        oraclePrice = basePrice,
        openOraclePrice = basePrice,
        priceToBeat = venuePriceToBeat ?: basePrice,
        basePrice = basePrice,
        realizedPrice = realizedPrice,
        predictedPrice = predictedPrice,
        pUp = pUp,
        pDown = pDown,
        marketUpOdds = observedUp,
        marketDownOdds = observedDown,
        marketImpliedUpProb = observedUp,
        marketImpliedDownProb = observedDown,
        marketYesAskPrice = observedUp,
        basisOffset = oracleBasisOffsetUsd,
        oracleBasisOffsetUsd = oracleBasisOffsetUsd,
        venuePriceToBeat = venuePriceToBeat,
        netEdge = netEdge,
        brier = brierContribution,
        brierContribution = brierContribution,
        logLoss = logLossContribution,
        logLossContribution = logLossContribution,
        settlementTimestamp = targetTimestamp,
        settledAt = targetTimestamp,
        snapshotCapturedAtMs = targetTimestamp,
    )
}
