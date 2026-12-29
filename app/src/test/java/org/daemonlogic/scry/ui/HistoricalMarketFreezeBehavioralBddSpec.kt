package org.daemonlogic.scry.ui

import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.toSettlementSnapshot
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

    @Test
    fun `locked odds retain recorded snapshot during fetch error and changing live ticks`() {
        val lockedSnapshot = settledRow(marketUp = 0.44, marketDown = 0.56).toSettlementSnapshot()

        val duringFetchError =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = lockedSnapshot,
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
            )
        assertEquals(0.44, duringFetchError.first!!, 0.0001)
        assertEquals(0.56, duringFetchError.second!!, 0.0001)

        val duringLiveTicks =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = lockedSnapshot,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertEquals(0.44, duringLiveTicks.first!!, 0.0001)
        assertEquals(0.56, duringLiveTicks.second!!, 0.0001)
    }

    @Test
    fun `locked row without observed quote stays unbound despite live ticks`() {
        val lockedSnapshot = settledRow(marketUp = null, marketDown = null).toSettlementSnapshot()
        assertNull(lockedSnapshot.marketUpOdds)
        assertNull(lockedSnapshot.marketDownOdds)
        assertNull(lockedSnapshot.marketImpliedUpProb)
        assertNull(lockedSnapshot.marketImpliedDownProb)
        assertNull(lockedSnapshot.marketYesAskPrice)

        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = lockedSnapshot,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertNull(up)
        assertNull(down)
    }

    @Test
    fun `genuine observed 0_52 ask is preserved as real market odds`() {
        val lockedSnapshot = settledRow(marketUp = 0.52, marketDown = 0.48).toSettlementSnapshot()
        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = lockedSnapshot,
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
            )
        assertEquals(0.52, up!!, 0.0001)
        assertEquals(0.48, down!!, 0.0001)
    }

    private fun settledRow(
        marketUp: Double?,
        marketDown: Double?,
    ): PredictionEntity =
        PredictionEntity(
            id = "settled-row",
            symbol = "BTCUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = 301_000L,
            basePrice = 100.0,
            predictedPrice = 101.0,
            upperBound = 102.0,
            lowerBound = 99.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = true,
            realizedPrice = 100.5,
            inCone = true,
            marketYesAskPrice = marketUp,
            marketDownAskPrice = marketDown,
        )
}
