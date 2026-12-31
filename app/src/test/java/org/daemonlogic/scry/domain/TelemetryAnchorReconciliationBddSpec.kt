package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.alignment.AssetOracleRegistry
import org.daemonlogic.scry.domain.alignment.BasisProvenance
import org.daemonlogic.scry.domain.alignment.OracleSource
import org.daemonlogic.scry.domain.alignment.OracleTick
import org.daemonlogic.scry.domain.alignment.SpotTick
import org.daemonlogic.scry.domain.alignment.alignPredictionToSpot
import org.daemonlogic.scry.ui.components.ReadoutProvenance
import org.daemonlogic.scry.ui.components.resolveMarketOdds
import org.daemonlogic.scry.ui.components.resolveReadoutTimestamp
import org.daemonlogic.scry.ui.components.resolveReadoutValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryAnchorReconciliationBddSpec {
    private fun row(
        id: String = "row-1",
        settled: Boolean = true,
        base: Double = 100.0,
        venue: Double? = 105.0,
        realized: Double? = 106.0,
        pUp: Double = 0.8,
        predicted: Double = 101.0,
        issued: Long = 1_000L,
        target: Long = 301_000L,
        basis: Double = -0.7,
        marketYesAsk: Double? = null,
        marketDownAsk: Double? = null,
        netEdge: Double = 0.2,
        errorPct: Double? = null,
        inCone: Boolean? = true,
        brier: Double? = null,
        logLoss: Double? = null,
    ): PredictionEntity =
        PredictionEntity(
            id = id,
            symbol = "BNBUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = issued,
            targetTimestamp = target,
            basePrice = base,
            predictedPrice = predicted,
            upperBound = 102.0,
            lowerBound = 99.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = settled,
            realizedPrice = realized,
            inCone = inCone,
            pUp = pUp,
            venuePriceToBeat = venue,
            oracleBasisOffsetUsd = basis,
            marketYesAskPrice = marketYesAsk,
            marketDownAskPrice = marketDownAsk,
            netEdge = netEdge,
            errorPct = errorPct,
            brierContribution = brier,
            logLossContribution = logLoss,
        )

    @Test
    fun `alignment always carries an explicit non-null provenance tag`() {
        val live =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = OracleTick(99.0, 990L),
                prediction = row(venue = 100.0),
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(OracleSource.ONCHAIN_PROXY, live.oracleSource)
        assertEquals(BasisProvenance.LIVE_ORACLE, live.provenance)

        val snapshot =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = null,
                prediction = row(issued = 990L, venue = 100.0),
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(OracleSource.SNAPSHOT, snapshot.oracleSource)
        assertEquals(BasisProvenance.SNAPSHOT_BASIS, snapshot.provenance)

        val none =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = OracleTick(99.0, 990L),
                prediction = row(venue = 100.0).copy(symbol = "BTCUSDT"),
            )
        assertEquals(OracleSource.NONE, none.oracleSource)
        assertEquals(BasisProvenance.NONE, none.provenance)
        assertNull(none.oracleBasisOffsetUsd)
    }

    @Test
    fun `historical lock freezes snapshot basis staleness past 60 seconds`() {
        val lockedAtMs = 1_700_000_300_000L
        val unlockedLater =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, lockedAtMs + 120_000L),
                oracleTick = null,
                prediction = row(issued = lockedAtMs - 120_000L, venue = 100.0),
                assetConfig = AssetOracleRegistry.configFor("BNB"),
                basisStaleThresholdMs = 60_000L,
            )
        assertTrue("Unlocked snapshot basis ages stale after 60s", unlockedLater.isBasisStale)

        val frozenAtCapture =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, lockedAtMs),
                oracleTick = null,
                prediction = row(issued = lockedAtMs - 120_000L, venue = 100.0),
                assetConfig = AssetOracleRegistry.configFor("BNB"),
                basisStaleThresholdMs = 60_000L,
                frozenAtMs = lockedAtMs,
            )
        assertFalse("Locked historical snapshot basis must not turn stale", frozenAtCapture.isBasisStale)
        assertEquals(-0.7, frozenAtCapture.oracleBasisOffsetUsd!!, 1e-9)
        assertEquals(0L, frozenAtCapture.basisAgeMs)

        val frozenMuchLater =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, lockedAtMs + 600_000L),
                oracleTick = null,
                prediction = row(issued = lockedAtMs - 120_000L, venue = 100.0),
                assetConfig = AssetOracleRegistry.configFor("BNB"),
                basisStaleThresholdMs = 60_000L,
                frozenAtMs = lockedAtMs,
            )
        assertFalse("Wall-clock time after locking must not age the frozen basis", frozenMuchLater.isBasisStale)
        assertEquals(frozenAtCapture.basisAgeMs, frozenMuchLater.basisAgeMs)
    }

    @Test
    fun `locked readout ignores live market quotes and uses snapshot values with provenance`() {
        val snapshot =
            row(
                marketYesAsk = null,
                marketDownAsk = null,
                errorPct = -0.08,
                inCone = false,
                brier = 0.0123,
                logLoss = 0.4567,
            ).copy(realizedPrice = 470.30, predictedPrice = 470.68, inCone = false).toSettlementSnapshot()

        val (up, down) =
            resolveMarketOdds(
                isHistoricalLocked = true,
                settlementSnapshot = snapshot,
                marketImpliedUpProb = 0.91,
                marketImpliedDownProb = 0.09,
            )
        assertNull(up)
        assertNull(down)

        val values =
            resolveReadoutValues(
                prediction = row().copy(realizedPrice = 999.0, inCone = true, errorPct = 9.9),
                aligned = null,
                settlementSnapshot = snapshot,
                isHistoricalLocked = true,
            )
        assertEquals(ReadoutProvenance.SNAPSHOT, values.provenance)
        assertEquals(470.30, values.realizedPrice!!, 1e-9)
        assertEquals(470.68, values.predictedPrice!!, 1e-9)
        assertEquals(-0.08, values.errorPct!!, 1e-9)
        assertEquals(false, values.inCone)
        assertEquals(0.0123, values.brierContribution!!, 1e-9)
        assertEquals(0.4567, values.logLossContribution!!, 1e-9)
        assertNull(values.marketYesAskPrice)
        assertNull(values.marketDownAskPrice)
        assertNull(resolveDisplayNetEdge(values.netEdge, values.marketYesAskPrice, values.marketDownAskPrice))
    }

    @Test
    fun `observed quote absence keeps dash dash while observed pair resolves`() {
        assertNull(resolveDisplayNetEdge(0.29, null, null))
        assertEquals(0.29, resolveDisplayNetEdge(0.29, 0.52, 0.48)!!, 1e-9)
        val values =
            resolveReadoutValues(
                prediction = row(marketYesAsk = 0.52, marketDownAsk = 0.48, netEdge = 0.29),
                aligned = null,
                settlementSnapshot = null,
                isHistoricalLocked = false,
            )
        assertEquals(0.52, values.marketYesAskPrice!!, 1e-9)
        assertEquals(0.48, values.marketDownAskPrice!!, 1e-9)
        assertEquals(0.29, resolveDisplayNetEdge(values.netEdge, values.marketYesAskPrice, values.marketDownAskPrice)!!, 1e-9)
    }

    @Test
    fun `zero and negative timestamps resolve to zero so the readout renders dash dash`() {
        val zero = row(settled = false, target = 0L)
        assertEquals(0L, resolveReadoutTimestamp(zero, null, isHistoricalLocked = false))
        assertEquals(0L, resolveReadoutTimestamp(zero.copy(targetTimestamp = -5L), null, isHistoricalLocked = false))
        val snapshot = SettlementSnapshot(settlementTimestamp = 0L)
        assertEquals(0L, resolveReadoutTimestamp(zero, snapshot, isHistoricalLocked = true))
        assertEquals(301_000L, resolveReadoutTimestamp(row(), null, isHistoricalLocked = false))
    }

    @Test
    fun `venue anchor reconciles direction cone deviation and brier log loss`() {
        val venueRow = row(pUp = 0.8, realized = 102.0, venue = 105.0, base = 100.0, inCone = false)
        val anchor = resolveSettlementAnchor(venueRow)
        assertEquals(SettlementAnchorMode.VENUE, anchor.mode)
        assertEquals(105.0, anchor.priceToBeat, 1e-9)
        assertFalse("Venue final 102 is below venue price to beat 105", anchor.isUp(102.0))
        assertTrue(anchor.detail.contains("venue price-to-beat"))

        val dir = UpDownHitRate.calculate(listOf(venueRow))
        assertEquals(1, dir.total)
        assertEquals("pUp 0.8 predicted UP, venue outcome DOWN, so no hit", 0, dir.hits)

        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 101.0,
                upperBound = 102.0,
                lowerBound = 99.0,
                storedPUp = 0.8,
                realizedPrice = 102.0,
                realizedVenuePrice = 102.0,
                venuePriceToBeat = 105.0,
            )
        assertEquals("Brier must use the venue DOWN outcome", 0.64, settled!!.brierContribution, 1e-9)
        assertEquals("Log loss must use the venue DOWN outcome", -kotlin.math.ln(0.2), settled.logLossContribution, 1e-9)
    }

    @Test
    fun `fallback rows stay out of the directional counter and use the explicit binance anchor`() {
        val fallback = row(pUp = 0.2, realized = 90.0, venue = null, base = 100.0)
        val anchor = resolveSettlementAnchor(fallback)
        assertEquals(SettlementAnchorMode.BINANCE_FALLBACK, anchor.mode)
        assertEquals(100.0, anchor.priceToBeat, 1e-9)
        assertFalse(anchor.isUp(90.0))
        assertTrue(anchor.detail.contains("Binance round-open base price"))

        val dir = UpDownHitRate.calculate(listOf(fallback))
        assertEquals(0, dir.total)
        assertEquals(0, dir.hits)
        assertEquals(1, dir.fallbackTotal)
        assertEquals(1, dir.fallbackHits)
    }
}
