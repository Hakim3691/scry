package org.daemonlogic.scry.domain.decision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionStripCalculatorBddSpec {
    private val start = 1_700_000_000_000L
    private val end = start + 300_000L

    @Test
    fun `countdown and expiry flags`() {
        val active = DecisionStripCalculator.calculate(start, end, nowMs = start + 60_000L)
        assertEquals("04:00", active.countdown)
        assertFalse(active.isRoundExpired)
        assertFalse(active.isNearExpiry)

        val near = DecisionStripCalculator.calculate(start, end, nowMs = end - 20_000L)
        assertTrue(near.isNearExpiry)
        assertFalse(near.isRoundExpired)

        val expired = DecisionStripCalculator.calculate(start, end, nowMs = end + 1_000L)
        assertTrue(expired.isRoundExpired)
        assertFalse(expired.isNearExpiry)
        assertEquals("00:00", expired.countdown)
    }

    @Test
    fun `vig from 41 and 60 percent is one percent`() {
        val r = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 41.0, impliedDown = 60.0)
        assertEquals(0.41, r.impliedUpProb!!, 1e-9)
        assertEquals(0.60, r.impliedDownProb!!, 1e-9)
        assertEquals(1.0, r.overroundPct!!, 1e-9)
    }

    @Test
    fun `both side edge and best side`() {
        val r =
            DecisionStripCalculator.calculate(
                start,
                end,
                nowMs = start,
                impliedUp = 0.40,
                impliedDown = 0.55,
                pUp = 0.60,
                pDown = 0.40,
            )
        assertEquals(0.20, r.upEdge!!, 1e-9)
        assertEquals(-0.15, r.downEdge!!, 1e-9)
        assertEquals("UP", r.bestSide)

        val none = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 0.6, impliedDown = 0.4, pUp = 0.5, pDown = 0.3)
        assertEquals("NONE", none.bestSide)
    }

    @Test
    fun `payoff guards reject invalid ask price`() {
        val zero = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 40.0, impliedDown = 60.0, stakeUsd = 10.0, askPrice = 0.0)
        assertNull(zero.estimatedShares)
        assertNull(zero.potentialPayoutUsd)
        assertNull(zero.potentialProfitUsd)
        assertNull(zero.breakEvenProb)

        val one = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 40.0, impliedDown = 60.0, stakeUsd = 10.0, askPrice = 1.0)
        assertNull(one.estimatedShares)

        val ok = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 40.0, impliedDown = 60.0, stakeUsd = 10.0, feeRate = 0.0, askPrice = 0.5)
        assertEquals(20.0, ok.estimatedShares!!, 1e-9)
        assertEquals(20.0, ok.potentialPayoutUsd!!, 1e-9)
        assertEquals(10.0, ok.potentialProfitUsd!!, 1e-9)
        assertEquals(0.5, ok.breakEvenProb!!, 1e-9)
    }

    @Test
    fun `basis risk triggers`() {
        val none = DecisionStripCalculator.calculate(start, end, nowMs = start, oracleSource = "NONE", oracleBasisOffsetUsd = 1.0)
        assertTrue(none.isBasisRiskHigh)
        assertEquals("NO ORACLE PROXY", none.guardrailReason)

        val stale = DecisionStripCalculator.calculate(start, end, nowMs = start, oracleSource = "ONCHAIN_PROXY", isBasisStale = true, oracleBasisOffsetUsd = 1.0)
        assertTrue(stale.isBasisRiskHigh)
        assertEquals("STALE BASIS", stale.guardrailReason)

        val nullBasis = DecisionStripCalculator.calculate(start, end, nowMs = start, oracleSource = "ONCHAIN_PROXY", oracleBasisOffsetUsd = null)
        assertTrue(nullBasis.isBasisRiskHigh)

        val smallDelta =
            DecisionStripCalculator.calculate(
                start,
                end,
                nowMs = start,
                oracleSource = "ONCHAIN_PROXY",
                oracleBasisOffsetUsd = 5.0,
                spotDeltaToTargetUsd = 2.0,
            )
        assertTrue(smallDelta.isBasisRiskHigh)
        assertEquals("BASIS RISK", smallDelta.guardrailReason)

        val ok =
            DecisionStripCalculator.calculate(
                start,
                end,
                nowMs = start,
                oracleSource = "ONCHAIN_PROXY",
                oracleBasisOffsetUsd = 1.0,
                spotDeltaToTargetUsd = 10.0,
            )
        assertFalse(ok.isBasisRiskHigh)
        assertEquals("OK", ok.guardrailReason)
    }
}
