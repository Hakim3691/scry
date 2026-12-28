package org.daemonlogic.scry.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictSeriesResolverBddSpec {
    @Test
    fun matchedAssetAndHorizonResolvesSlug() {
        val resolver =
            PredictSeriesResolver(
                listOf(
                    SeriesDescriptor("bnb-updown-5m", "BNB", 300, true),
                ),
            )
        val result = resolver.resolve("bnb", 300)
        assertTrue(result is SeriesLookupResult.Matched)
        assertEquals("bnb-updown-5m", (result as SeriesLookupResult.Matched).slug)
        assertEquals(300, result.intervalSeconds)
    }

    @Test
    fun binanceOnlyAssetIsUnsupported() {
        val resolver = PredictSeriesResolver(emptyList())
        val result = resolver.resolve("SOL", 300)
        assertTrue(result is SeriesLookupResult.UnsupportedAsset)
        assertEquals("SOL", (result as SeriesLookupResult.UnsupportedAsset).asset)
    }

    @Test
    fun supportedAssetUnsupportedHorizonIsUnsupported() {
        val resolver =
            PredictSeriesResolver(
                listOf(SeriesDescriptor("bnb-updown-5m", "BNB", 300, true)),
            )
        val result = resolver.resolve("BNB", 900)
        assertTrue(result is SeriesLookupResult.UnsupportedHorizon)
    }
}
