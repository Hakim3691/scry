package org.daemonlogic.scry.ui

import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.ui.components.resolveMarketOdds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoricalMarketFreezeBehavioralBddSpec {
    private val snapshot =
        SettlementSnapshot(
            marketImpliedUpProb = 0.42,
            marketImpliedDownProb = 0.58,
            marketYesAskPrice = 0.42,
        )

    @Test
    fun `locked odds ignore live updates`() {
        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = snapshot,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertEquals(0.42, up!!, 0.0001)
        assertEquals(0.58, down!!, 0.0001)
    }

    @Test
    fun `locked odds use snapshot yes ask when implied probs absent`() {
        val snap = SettlementSnapshot(marketYesAskPrice = 0.33)
        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = snap,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertEquals(0.33, up!!, 0.0001)
        assertEquals(0.67, down!!, 0.0001)
    }

    @Test
    fun `locked odds are null when snapshot has no market data`() {
        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = SettlementSnapshot(),
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertNull(up)
        assertNull(down)
    }

    @Test
    fun `live odds apply after return to live or reset`() {
        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = false,
                settlementSnapshot = snapshot,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertEquals(0.91, up!!, 0.0001)
        assertEquals(0.09, down!!, 0.0001)
    }
}
