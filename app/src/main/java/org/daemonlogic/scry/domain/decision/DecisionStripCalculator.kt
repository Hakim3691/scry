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
        val impliedUpProb: Double,
        val impliedDownProb: Double,
        val overroundPct: Double,
        val upEdge: Double,
        val downEdge: Double,
        val bestSide: String,
        val estimatedShares: Double?,
        val potentialPayoutUsd: Double?,
        val potentialProfitUsd: Double?,
        val breakEvenProb: Double?,
        val isBasisRiskHigh: Boolean,
        val guardrailReason: String,
    )

    private fun normalizeProb(value: Double): Double = if (value > 1.0) value / 100.0 else value

    private fun fmtTime(ms: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(ms))
    }

    private fun fmtCountdown(remainingMs: Long): String {
        val total = if (remainingMs < 0) 0L else remainingMs
        val mins = (total / 60_000L).toInt()
        val secs = ((total % 60_000L) / 1000L).toInt()
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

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
        oracleSource: String = "NONE",
        isBasisStale: Boolean = false,
        oracleBasisOffsetUsd: Double? = null,
        spotDeltaToTargetUsd: Double? = null,
    ): Result {
        val impliedUpProb = normalizeProb(impliedUp).coerceIn(0.0, 1.0)
        val impliedDownProb = normalizeProb(impliedDown).coerceIn(0.0, 1.0)
        val overroundPct = (impliedUpProb + impliedDownProb - 1.0) * 100.0
        val upEdge = pUp - impliedUpProb
        val downEdge = pDown - impliedDownProb
        val bestSide =
            when {
                upEdge <= 0.0 && downEdge <= 0.0 -> "NONE"
                upEdge >= downEdge -> "UP"
                else -> "DOWN"
            }

        val remaining = roundEndMs - nowMs
        val isRoundExpired = nowMs >= roundEndMs
        val isNearExpiry = !isRoundExpired && remaining <= 30_000L
        val roundWindow = "${fmtTime(roundStartMs)} -> ${fmtTime(roundEndMs)}"
        val countdown = fmtCountdown(remaining)

        val (estimatedShares, potentialPayoutUsd, potentialProfitUsd, breakEvenProb) =
            if (askPrice <= 0.0 || askPrice >= 1.0) {
                Tuple4(null, null, null, null)
            } else {
                val shares = (stakeUsd * (1.0 - feeRate)) / askPrice
                val payout = shares * (1.0 - feeRate)
                val profit = payout - stakeUsd
                Tuple4(shares, payout, profit, askPrice)
            }

        val basis = oracleBasisOffsetUsd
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
        oracleSource: String = "NONE",
        isBasisStale: Boolean = false,
        oracleBasisOffsetUsd: Double? = null,
        spotDeltaToTargetUsd: Double? = null,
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
            oracleSource,
            isBasisStale,
            oracleBasisOffsetUsd,
            spotDeltaToTargetUsd,
        )

    private data class Tuple4<A, B, C, D>(
        val a: A,
        val b: B,
        val c: C,
        val d: D,
    )
}
