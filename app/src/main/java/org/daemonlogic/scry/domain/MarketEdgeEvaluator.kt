package org.daemonlogic.scry.domain

/**
 * Applies the fail-closed gating rules for a prediction-market trade.
 */
object MarketEdgeEvaluator {
    data class Result(
        val isTrade: Boolean,
        val gateReason: String,
    )

    const val REASON_NO_SESSION = "NO TRADE"
    const val REASON_WIDE_CONE = "WIDE CONE"
    const val REASON_LOW_EDGE = "NO TRADE"
    const val REASON_OK = "TRADE"

    fun evaluate(
        hasSession: Boolean,
        q50: Double,
        priceToBeat: Double,
        pUp: Double,
        marketYesAskPrice: Double? = null,
        spreadBuffer: Double = 0.0,
        feeBuffer: Double = 0.0,
        oracleBasisOffsetUsd: Double = 0.0,
        edgeThreshold: Double = 0.0,
    ): Result {
        if (!hasSession) return Result(false, REASON_NO_SESSION)
        if (!q50.isFinite() || !priceToBeat.isFinite() || !pUp.isFinite()) {
            return Result(false, REASON_NO_SESSION)
        }
        if (kotlin.math.abs(q50 - priceToBeat) <= spreadBuffer + kotlin.math.abs(oracleBasisOffsetUsd)) {
            return Result(false, REASON_WIDE_CONE)
        }
        if (marketYesAskPrice != null) {
            val netEdge = kotlin.math.abs(pUp - marketYesAskPrice) - feeBuffer
            if (netEdge < edgeThreshold) return Result(false, REASON_LOW_EDGE)
        }
        return Result(true, REASON_OK)
    }
}
