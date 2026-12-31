package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class UpDownHitRateBddSpec {
    private fun row(
        settled: Boolean,
        pUp: Double,
        realized: Double,
        base: Double,
        venue: Double?,
    ): PredictionEntity =
        PredictionEntity(
            id = "id",
            symbol = "BNB",
            horizonId = "5m",
            horizonLabel = "5m",
            modelType = "m",
            minutes = 5,
            issuedTimestamp = 0L,
            targetTimestamp = 0L,
            basePrice = base,
            predictedPrice = base,
            upperBound = base,
            lowerBound = base,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = settled,
            realizedPrice = realized,
            pUp = pUp,
            venuePriceToBeat = venue,
        )

    @Test
    fun `given venue and binance-fallback rounds when calculated then fallback stays out of the predict fun counter`() {
        val venueRound = row(true, 0.8, 110.0, 100.0, 105.0) // venue hit
        val fallbackRound = row(true, 0.2, 90.0, 100.0, null) // binance fallback, pDown hit
        val result = UpDownHitRate.calculate(listOf(venueRound, fallbackRound))
        assertEquals(1, result.total)
        assertEquals(1, result.hits)
        assertEquals(1, result.fallbackTotal)
        assertEquals(1, result.fallbackHits)
    }

    @Test
    fun `given only fallback rounds when calculated then the predict fun counter is empty`() {
        val fallbackRound = row(true, 0.2, 90.0, 100.0, null)
        val result = UpDownHitRate.calculate(listOf(fallbackRound))
        assertEquals(0, result.total)
        assertEquals(0, result.hits)
        assertEquals(1, result.fallbackTotal)
        assertEquals(1, result.fallbackHits)
        assertEquals("Dir: -- (0/0)", UpDownHitRate.format(result))
    }

    @Test
    fun `given venue round when realized stays above venue anchor then an up call is a hit`() {
        val row = row(true, 0.8, 102.0, 100.0, 100.0)
        val result = UpDownHitRate.calculate(listOf(row))
        assertEquals(1, result.total)
        assertEquals(1, result.hits)
    }

    @Test
    fun `given venue round when realized stays above venue anchor then a down call is a miss`() {
        val row = row(true, 0.2, 102.0, 100.0, 100.0)
        val result = UpDownHitRate.calculate(listOf(row))
        assertEquals(1, result.total)
        assertEquals(0, result.hits)
    }

    @Test
    fun `given no settled rounds when calculated then empty state`() {
        val result = UpDownHitRate.calculate(emptyList())
        assertEquals(0, result.total)
        assertEquals(0, result.fallbackTotal)
        assertEquals("Dir: -- (0/0)", UpDownHitRate.format(result))
    }
}
