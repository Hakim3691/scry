package org.daemonlogic.scry.domain.decision

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object DecisionStripCalculator {
    data class Result(
        val roundWindow: String,
        val countdown: String,
        val isRoundExpired: Boolean,
        val isNearExpiry: Boolean,
        val isEnded: Boolean = isRoundExpired,
        val isSettled: Boolean = false,
        val marketPhase: String = if (isRoundExpired) "ENDED" else "LIVE",
        val impliedUpProb: Double? = null,
        val impliedDownProb: Double? = null,
        val overroundPct: Double? = null,
        val upEdge: Double? = null,
        val downEdge: Double? = null,
        val bestSide: String = "NONE",
        val estimatedShares: Double? = null,
        val potentialPayoutUsd: Double? = null,
        val potentialProfitUsd: Double? = null,
        val breakEvenProb: Double? = null,
        val isBasisRiskHigh: Boolean = true,
        val guardrailReason: String = "NO ORACLE PROXY",
        val isProxyBasis: Boolean = false,
        val hasValidOdds: Boolean = false,
        val hasValidStake: Boolean = false,
    )

    private fun normalizeProb(value: Double): Double = if (value > 1.0) value / 100.0 else value

    private fun fmtTime(
        ms: Long,
        includeDate: Boolean,
    ): String {
        val sdf = SimpleDateFormat(if (includeDate) "MMM dd HH:mm:ss" else "HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }

    private fun fmtCountdown(remainingMs: Long): String {
        val total = if (remainingMs < 0) 0L else remainingMs
        val mins = (total / 60_000L).toInt()
        val secs = ((total % 60_000L) / 1000L).toInt()
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private fun dayKey(ms: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }

    /**
     * Payoff math (fee-inclusive round trip, documented for tests):
     *   - valid odds: 0 < impliedUp < 100 and 0 < impliedDown < 100 (raw percent or probability accepted)
     *   - vig (overround) = impliedUpProb + impliedDownProb - 1, in percent
     *   - upEdge = model pUp - impliedUpProb; downEdge = model pDown - impliedDownProb
     *   - ask = marketYesAskPrice when it is in (0,1), otherwise the supplied askPrice
     *   - estimatedShares = stakeUsd * (1 - feeRate) / ask
     *   - potentialPayoutUsd = estimatedShares * (1 - feeRate)
     *   - potentialProfitUsd = potentialPayoutUsd - stakeUsd
     *   - breakEvenProb = ask (probability at which the contract breaks even)
     * Missing/invalid odds, stake <= 0, or an ask outside (0,1) yield N/A for all payoff fields.
     */
    fun calculate(
        roundStartMs: Long,
        roundEndMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        impliedUp: Double = 0.0,
        impliedDown: Double = 0.0,
        pUp: Double = 0.0,
        pDown: Double = 0.0,
        stakeUsd: Double = 0.0,
        feeRate: Double = 0.0,
        askPrice: Double = 0.0,
        marketYesAskPrice: Double = 0.0,
        oracleSource: String = "NONE",
        isBasisStale: Boolean = false,
        oracleBasisOffsetUsd: Double? = null,
        spotDeltaToTargetUsd: Double? = null,
        clockOffsetMs: Long = 0L,
        isSettled: Boolean = false,
    ): Result {
        val syncedNow = nowMs + clockOffsetMs
        val hasValidOdds = impliedUp > 0.0 && impliedUp < 100.0 && impliedDown > 0.0 && impliedDown < 100.0
        val impliedUpProb = if (hasValidOdds) normalizeProb(impliedUp).coerceIn(0.0, 1.0) else null
        val impliedDownProb = if (hasValidOdds) normalizeProb(impliedDown).coerceIn(0.0, 1.0) else null
        val overroundPct = if (hasValidOdds && impliedUpProb != null && impliedDownProb != null) (impliedUpProb + impliedDownProb - 1.0) * 100.0 else null
        val upEdge = if (hasValidOdds && impliedUpProb != null) pUp - impliedUpProb else null
        val downEdge = if (hasValidOdds && impliedDownProb != null) pDown - impliedDownProb else null
        val bestSide =
            if (!hasValidOdds) {
                "NONE"
            } else {
                when {
                    (upEdge ?: 0.0) <= 0.0 && (downEdge ?: 0.0) <= 0.0 -> "NONE"
                    (upEdge ?: 0.0) >= (downEdge ?: 0.0) -> "UP"
                    else -> "DOWN"
                }
            }

        val remaining = roundEndMs - syncedNow
        val isRoundExpired = syncedNow >= roundEndMs
        val isNearExpiry = !isRoundExpired && remaining <= 30_000L
        val includeDate = dayKey(roundStartMs) != dayKey(syncedNow)
        val roundWindow = "${fmtTime(roundStartMs, includeDate)} -> ${fmtTime(roundEndMs, includeDate)}"
        val countdown = fmtCountdown(remaining)
        val marketPhase =
            when {
                isSettled && isRoundExpired -> "SETTLED"
                isRoundExpired -> "ENDED"
                else -> "LIVE"
            }

        val hasValidStake = stakeUsd > 0.0
        val effectiveAsk = if (marketYesAskPrice > 0.0 && marketYesAskPrice < 1.0) marketYesAskPrice else askPrice
        val (estimatedShares, potentialPayoutUsd, potentialProfitUsd, breakEvenProb) =
            if (!hasValidOdds || !hasValidStake || effectiveAsk <= 0.0 || effectiveAsk >= 1.0) {
                Tuple4(null, null, null, null)
            } else {
                val shares = (stakeUsd * (1.0 - feeRate)) / effectiveAsk
                val payout = shares * (1.0 - feeRate)
                val profit = payout - stakeUsd
                Tuple4(shares, payout, profit, effectiveAsk)
            }

        val basis = oracleBasisOffsetUsd
        val isProxyBasis = oracleSource.contains("PROXY", ignoreCase = true)
        val isBasisRiskHigh =
            when {
                oracleSource.equals("NONE", ignoreCase = true) -> true
                isBasisStale -> true
                basis == null -> true
                spotDeltaToTargetUsd != null && kotlin.math.abs(spotDeltaToTargetUsd) < kotlin.math.abs(basis) -> true
                else -> false
            }
        val guardrailReason =
            when {
                oracleSource.equals("NONE", ignoreCase = true) || basis == null -> "NO ORACLE PROXY"
                isBasisStale -> "STALE BASIS"
                spotDeltaToTargetUsd != null && kotlin.math.abs(spotDeltaToTargetUsd) < kotlin.math.abs(basis) -> "BASIS RISK"
                else -> "OK"
            }

        return Result(
            roundWindow = roundWindow,
            countdown = countdown,
            isRoundExpired = isRoundExpired,
            isNearExpiry = isNearExpiry,
            isEnded = isRoundExpired,
            isSettled = isSettled && isRoundExpired,
            marketPhase = marketPhase,
            impliedUpProb = impliedUpProb,
            impliedDownProb = impliedDownProb,
            overroundPct = overroundPct,
            upEdge = upEdge,
            downEdge = downEdge,
            bestSide = bestSide,
            estimatedShares = estimatedShares,
            potentialPayoutUsd = potentialPayoutUsd,
            potentialProfitUsd = potentialProfitUsd,
            breakEvenProb = breakEvenProb,
            isBasisRiskHigh = isBasisRiskHigh,
            guardrailReason = guardrailReason,
            isProxyBasis = isProxyBasis,
            hasValidOdds = hasValidOdds,
            hasValidStake = hasValidStake,
        )
    }

    fun evaluate(
        roundStartMs: Long,
        roundEndMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        impliedUp: Double = 0.0,
        impliedDown: Double = 0.0,
        pUp: Double = 0.0,
        pDown: Double = 0.0,
        stakeUsd: Double = 0.0,
        feeRate: Double = 0.0,
        askPrice: Double = 0.0,
        marketYesAskPrice: Double = 0.0,
        oracleSource: String = "NONE",
        isBasisStale: Boolean = false,
        oracleBasisOffsetUsd: Double? = null,
        spotDeltaToTargetUsd: Double? = null,
        clockOffsetMs: Long = 0L,
        isSettled: Boolean = false,
    ): Result =
        calculate(
            roundStartMs,
            roundEndMs,
            nowMs,
            impliedUp,
            impliedDown,
            pUp,
            pDown,
            stakeUsd,
            feeRate,
            askPrice,
            marketYesAskPrice,
            oracleSource,
            isBasisStale,
            oracleBasisOffsetUsd,
            spotDeltaToTargetUsd,
            clockOffsetMs,
            isSettled,
        )

    private data class Tuple4<A, B, C, D>(
        val a: A,
        val b: B,
        val c: C,
        val d: D,
    )
}
