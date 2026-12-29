package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class UpDownHitRateInvalidRealizedBddSpec {
    private fun row(
        settled: Boolean,
        pUp: Double,
        realized: Double?,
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
    fun `null realized price is skipped`() {
        val valid = row(true, 0.8, 110.0, 100.0, 105.0)
        val invalid = row(true, 0.2, null, 100.0, null)
        val result = UpDownHitRate.calculate(listOf(valid, invalid))
        assertEquals(1, result.total)
        assertEquals(1, result.hits)
        assertEquals(1, result.invalidTotal)
    }

    @Test
    fun `non-positive realized price is skipped`() {
        val invalid = row(true, 0.2, 0.0, 100.0, null)
        val result = UpDownHitRate.calculate(listOf(invalid))
        assertEquals(0, result.total)
        assertEquals(1, result.invalidTotal)
    }
}
