package org.daemonlogic.scry.domain.decision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionStripCalculatorMathBddSpec {
    private val start = 1_700_000_000_000L
    private val end = start + 300_000L

    @Test
    fun `market phase transitions to ended and settled`() {
        val active = DecisionStripCalculator.calculate(start, end, nowMs = start + 60_000L)
        assertEquals("LIVE", active.marketPhase)
        assertFalse(active.isRoundExpired)

        val expired = DecisionStripCalculator.calculate(start, end, nowMs = end + 1_000L)
        assertTrue(expired.isRoundExpired)
        assertEquals("ENDED", expired.marketPhase)

        val settled = DecisionStripCalculator.calculate(start, end, nowMs = end + 1_000L, isSettled = true)
        assertEquals("SETTLED", settled.marketPhase)
        assertTrue(settled.isSettled)
    }

    @Test
    fun `clock offset moves expiry boundary`() {
        val withoutOffset = DecisionStripCalculator.calculate(start, end, nowMs = end - 1_000L, clockOffsetMs = 0L)
        assertFalse(withoutOffset.isRoundExpired)

        val withOffset = DecisionStripCalculator.calculate(start, end, nowMs = end - 1_000L, clockOffsetMs = 2_000L)
        assertTrue(withOffset.isRoundExpired)
        assertEquals("00:00", withOffset.countdown)
    }

    @Test
    fun `market yes ask price drives payoff math`() {
        val r =
            DecisionStripCalculator.calculate(
                start,
                end,
                nowMs = start,
                impliedUp = 40.0,
                impliedDown = 60.0,
                pUp = 0.60,
                pDown = 0.40,
                stakeUsd = 10.0,
                feeRate = 0.01,
                marketYesAskPrice = 0.52,
            )
        assertEquals(0.20, r.upEdge!!, 1e-9)
        assertEquals(-0.20, r.downEdge!!, 1e-9)
        val expectedShares = (10.0 * 0.99) / 0.52
        assertEquals(expectedShares, r.estimatedShares!!, 1e-9)
        assertEquals(expectedShares * 0.99, r.potentialPayoutUsd!!, 1e-9)
        assertEquals(expectedShares * 0.99 - 10.0, r.potentialProfitUsd!!, 1e-9)
        assertEquals(0.52, r.breakEvenProb!!, 1e-9)
    }

    @Test
    fun `invalid odds and stake produce na payoff`() {
        val badOdds = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 0.0, impliedDown = 60.0, stakeUsd = 10.0, askPrice = 0.5)
        assertNull(badOdds.impliedUpProb)
        assertNull(badOdds.overroundPct)
        assertNull(badOdds.upEdge)
        assertNull(badOdds.downEdge)
        assertNull(badOdds.estimatedShares)

        val highOdds = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 100.0, impliedDown = 60.0, stakeUsd = 10.0, askPrice = 0.5)
        assertNull(highOdds.estimatedShares)

        val badStake = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 40.0, impliedDown = 60.0, stakeUsd = 0.0, askPrice = 0.5)
        assertFalse(badStake.hasValidStake)
        assertNull(badStake.estimatedShares)
        assertNull(badStake.potentialProfitUsd)
        assertNull(badStake.breakEvenProb)
    }

    @Test
    fun `round window includes date when round is not today`() {
        val r =
            DecisionStripCalculator.calculate(start, end, nowMs = start - 86_400_000L)
        assertTrue(r.roundWindow.contains("Nov") || r.roundWindow.contains("2023") || r.roundWindow.length > 20)
    }

    @Test
    fun `invalid ask price produces na payoff`() {
        val r = DecisionStripCalculator.calculate(start, end, nowMs = start, impliedUp = 40.0, impliedDown = 60.0, stakeUsd = 10.0, askPrice = 0.0, marketYesAskPrice = 0.0)
        assertNull(r.estimatedShares)
        assertNull(r.potentialPayoutUsd)
        assertNull(r.potentialProfitUsd)
        assertNull(r.breakEvenProb)
    }
}
