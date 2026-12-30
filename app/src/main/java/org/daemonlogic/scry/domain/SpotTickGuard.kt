package org.daemonlogic.scry.domain

import kotlin.math.abs

/**
 * Bounds and provenance guard for live Spot ticks.
 *
 * A single tick farther than [maxSingleTickDeviationPct] from the last accepted price is
 * held instead of overwriting the quoted Spot. A fast valid move is not frozen: when
 * [confirmationCount] consecutive ticks cluster within [confirmationBandPct] of the
 * candidate, the move is confirmed and accepted. Out-of-order, future-dated, stale, and
 * non-positive ticks are rejected before they reach the UI or the prediction engine.
 */
class SpotTickGuard(
    private val maxSingleTickDeviationPct: Double = 0.005,
    private val confirmationBandPct: Double = 0.005,
    private val confirmationCount: Int = 2,
    private val maxFutureSkewMs: Long = 5_000L,
    private val maxTickAgeMs: Long = 60_000L,
) {
    data class Decision(
        val accepted: Boolean,
        val price: Double?,
        val reason: String,
    )

    private var lastAcceptedPrice: Double? = null
    private var lastAcceptedTimestampMs: Long = 0L
    private var pendingOutlierPrice: Double? = null
    private var pendingOutlierCount: Int = 0

    fun reset() {
        lastAcceptedPrice = null
        lastAcceptedTimestampMs = 0L
        pendingOutlierPrice = null
        pendingOutlierCount = 0
    }

    /**
     * Accept or reject one tick. [timestampMs] is the exchange timestamp when known;
     * pass `0` when the source has no exchange timestamp. [nowMs] is the local clock.
     */
    fun accept(
        price: Double,
        timestampMs: Long = 0L,
        nowMs: Long = timestampMs,
    ): Decision {
        if (!price.isFinite() || price <= 0.0) {
            return Decision(accepted = false, price = lastAcceptedPrice, reason = "invalid_price")
        }
        if (timestampMs > 0L) {
            if (lastAcceptedTimestampMs > 0L && timestampMs < lastAcceptedTimestampMs) {
                return Decision(accepted = false, price = lastAcceptedPrice, reason = "out_of_order")
            }
            if (nowMs > 0L && timestampMs > nowMs + maxFutureSkewMs) {
                return Decision(accepted = false, price = lastAcceptedPrice, reason = "future_timestamp")
            }
            if (nowMs > 0L && nowMs - timestampMs > maxTickAgeMs) {
                return Decision(accepted = false, price = lastAcceptedPrice, reason = "stale_tick")
            }
        }

        val previous = lastAcceptedPrice
        if (previous == null) {
            acceptPrice(price, timestampMs)
            return Decision(accepted = true, price = price, reason = "initial")
        }

        val deviationPct = abs(price - previous) / previous
        if (deviationPct <= maxSingleTickDeviationPct) {
            pendingOutlierPrice = null
            pendingOutlierCount = 0
            acceptPrice(price, timestampMs)
            return Decision(accepted = true, price = price, reason = "accepted")
        }

        val pending = pendingOutlierPrice
        if (pending != null && abs(price - pending) / pending <= confirmationBandPct) {
            pendingOutlierCount += 1
            pendingOutlierPrice = price
            if (pendingOutlierCount >= confirmationCount) {
                pendingOutlierPrice = null
                pendingOutlierCount = 0
                acceptPrice(price, timestampMs)
                return Decision(accepted = true, price = price, reason = "momentum_confirmed")
            }
            return Decision(accepted = false, price = previous, reason = "outlier_unconfirmed")
        }

        pendingOutlierPrice = price
        pendingOutlierCount = 1
        return Decision(accepted = false, price = previous, reason = "outlier_rejected")
    }

    private fun acceptPrice(
        price: Double,
        timestampMs: Long,
    ) {
        lastAcceptedPrice = price
        if (timestampMs > lastAcceptedTimestampMs) {
            lastAcceptedTimestampMs = timestampMs
        }
    }
}
