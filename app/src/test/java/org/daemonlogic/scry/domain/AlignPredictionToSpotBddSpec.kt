package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignPredictionToSpotBddSpec {
    private fun prediction(
        symbol: String = "BNBUSDT",
        basis: Double = 0.0,
        issued: Long = 1_000L,
        predicted: Double = 105.0,
    ): PredictionEntity =
        PredictionEntity(
            id = "id",
            symbol = symbol,
            horizonId = "15m",
            horizonLabel = "15m",
            modelType = "m",
            minutes = 15,
            issuedTimestamp = issued,
            targetTimestamp = issued + 900_000L,
            basePrice = 100.0,
            predictedPrice = predicted,
            upperBound = 110.0,
            lowerBound = 90.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = false,
            oracleBasisOffsetUsd = basis,
        )

    @Test
    fun `positive basis is preserved and estimated oracle subtracts it`() {
        val row = prediction(basis = 2.0)
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = OracleTick(98.0, 990L),
                prediction = row,
                assetConfig = AssetOracleConfig.unmapped("BNBUSDT").copy(chainlinkBscFeedAddress = "0xabc", mapped = true),
            )
        assertEquals(100.0, out.binanceSpotUsd, 1e-9)
        assertEquals(2.0, out.oracleBasisOffsetUsd!!, 1e-9)
        assertEquals(98.0, out.estimatedOracleUsd!!, 1e-9)
        assertEquals(OracleSource.ONCHAIN_PROXY, out.oracleSource)
        assertTrue(!out.isBasisStale)
    }

    @Test
    fun `negative basis keeps sign`() {
        val row = prediction(basis = -3.0)
        val out =
            alignPredictionToSpot(
                spotPriceUsd = 100.0,
                oraclePriceUsd = 103.0,
                prediction = row,
                oracleUpdatedAtMs = 990L,
                spotTimestampMs = 1_000L,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(-3.0, out.oracleBasisOffsetUsd!!, 1e-9)
        assertEquals(103.0, out.estimatedOracleUsd!!, 1e-9)
    }

    @Test
    fun `zero basis is zero not null for mapped asset`() {
        val row = prediction(basis = 0.0)
        val out =
            alignPredictionToSpot(
                spotPriceUsd = 100.0,
                oraclePriceUsd = 100.0,
                prediction = row,
                oracleUpdatedAtMs = 990L,
                spotTimestampMs = 1_000L,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(0.0, out.oracleBasisOffsetUsd!!, 1e-9)
    }

    @Test
    fun `null oracle fallback uses snapshot basis when mapped`() {
        val row = prediction(basis = 1.5, issued = 995L)
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = null,
                prediction = row,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(1.5, out.oracleBasisOffsetUsd!!, 1e-9)
        assertEquals(OracleSource.SNAPSHOT, out.oracleSource)
    }

    @Test
    fun `null oracle fallback is null for unmapped asset`() {
        val row = prediction(symbol = "BTCUSDT", basis = 1.5)
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = null,
                prediction = row,
            )
        assertNull(out.oracleBasisOffsetUsd)
        assertEquals(OracleSource.NONE, out.oracleSource)
        assertNull(out.estimatedOracleUsd)
    }

    @Test
    fun `stale updatedAt sets isBasisStale`() {
        val row = prediction()
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 10_000L),
                oracleTick = OracleTick(99.0, 0L),
                prediction = row,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
                basisStaleThresholdMs = 100L,
            )
        assertTrue(out.isBasisStale)
    }

    @Test
    fun `clockOffsetMs normalization can un-stale`() {
        val row = prediction()
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = OracleTick(99.0, 950L),
                prediction = row,
                clockOffsetMs = 100L,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
                basisStaleThresholdMs = 100L,
            )
        // age = 1000 + 100 - 950 = 150 > 100 -> stale; check normalization applied
        assertTrue(out.isBasisStale)
    }

    @Test
    fun `unmapped asset has null basis even with oracle tick`() {
        val row = prediction(symbol = "BTCUSDT", basis = 1.5)
        val out =
            alignPredictionToSpot(
                spotTick = SpotTick(100.0, 1_000L),
                oracleTick = OracleTick(99.0, 990L),
                prediction = row,
            )
        assertNull(out.oracleBasisOffsetUsd)
        assertEquals(OracleSource.NONE, out.oracleSource)
    }

    @Test
    fun `target and delta formulas`() {
        val row = prediction(predicted = 110.0)
        val out =
            alignPredictionToSpot(
                spotPriceUsd = 100.0,
                oraclePriceUsd = 98.0,
                prediction = row,
                oracleUpdatedAtMs = 990L,
                spotTimestampMs = 1_000L,
                assetConfig = AssetOracleRegistry.configFor("BNB"),
            )
        assertEquals(112.0, out.targetSpotEquivalentUsd!!, 1e-9)
        assertEquals(12.0, out.spotDeltaToTargetUsd!!, 1e-9)
    }

    @Test
    fun `registry maps only BNB to feed`() {
        assertTrue(AssetOracleRegistry.isMapped("BNB"))
        assertTrue(!AssetOracleRegistry.isMapped("BTC"))
        assertEquals("BNBUSDT", AssetOracleRegistry.configFor("BNB").spotPair)
    }
}
