package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.RoundMatch
import org.daemonlogic.scry.domain.alignment.SpotTick
import org.daemonlogic.scry.domain.alignment.alignPredictionToSpot
import org.junit.Assert.assertEquals
import org.junit.Test

class NullVenuePathBddSpec {
    @Test
    fun `settlement snapshot price to beat falls back to base price when venue is null`() {
        val entity =
            PredictionEntity(
                id = "null-venue-1",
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
                settled = false,
                venuePriceToBeat = null,
            )
        val snapshot = entity.toSettlementSnapshot()
        assertEquals(100.0, snapshot.priceToBeat!!, 1e-12)
        assertEquals(null, snapshot.venuePriceToBeat)
    }

    @Test
    fun `align prediction to spot uses base price when venue price to beat is null`() {
        val entity =
            PredictionEntity(
                id = "null-venue-2",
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
                settled = false,
                venuePriceToBeat = null,
            )
        val aligned =
            alignPredictionToSpot(
                spotTick = SpotTick(101.0, 1_000L),
                prediction = entity,
            )
        assertEquals(100.0, aligned.priceToBeatSpotUsd!!, 1e-12)
    }

    @Test
    fun `up down hit rate treats null venue price to beat as fallback`() {
        val entity =
            PredictionEntity(
                id = "null-venue-3",
                symbol = "BNB",
                horizonId = "5m",
                horizonLabel = "5m",
                modelType = "m",
                minutes = 5,
                issuedTimestamp = 0L,
                targetTimestamp = 0L,
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 100.0,
                lowerBound = 100.0,
                muK = 0.0,
                muP = 0.0,
                muAlpha = 0.0,
                settled = true,
                realizedPrice = 90.0,
                pUp = 0.2,
                venuePriceToBeat = null,
            )
        val result = UpDownHitRate.calculate(listOf(entity))
        assertEquals(1, result.fallbackTotal)
        assertEquals(1, result.total)
    }

    @Test
    fun `predict fun round match venue final price defaults to null`() {
        val match =
            RoundMatch(
                marketId = "m",
                slug = "s",
                endsAtMs = 1L,
            )
        assertEquals(null, match.venueFinalPrice)
        assertEquals(null, match.venueStartPrice)
    }

    @Test
    fun `settlement snapshot keeps venue price to beat when present`() {
        val entity =
            PredictionEntity(
                id = "venue-present",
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
                settled = false,
                venuePriceToBeat = 105.0,
            )
        val snapshot = entity.toSettlementSnapshot()
        assertEquals(105.0, snapshot.priceToBeat!!, 1e-12)
        assertEquals(105.0, snapshot.venuePriceToBeat!!, 1e-12)
    }
}
