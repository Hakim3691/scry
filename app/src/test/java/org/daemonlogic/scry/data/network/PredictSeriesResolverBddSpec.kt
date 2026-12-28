package org.daemonlogic.scry.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictSeriesResolverBddSpec {
    private val catalog =
        listOf(
            SeriesDescriptor("bnb-updown-5m", "BNB", 300, true, "CRYPTO_UP_DOWN"),
            SeriesDescriptor("bnb-updown-5m-default", "BNB", 300, true, "DEFAULT"),
            SeriesDescriptor("bnb-updown-15m", "BNB", 900, true, "CRYPTO_UP_DOWN"),
            SeriesDescriptor("eth-updown-5m", "ETH", 300, true, "CRYPTO_UP_DOWN"),
            SeriesDescriptor("bnb-updown-5m-inactive", "BNB", 300, false, "CRYPTO_UP_DOWN"),
        )

    @Test
    fun normalizesBinanceSymbols() {
        assertEquals("BNB", normalizeBaseAsset("BNBUSDT"))
        assertEquals("BNB", normalizeBaseAsset("bnb"))
        assertEquals("BNB", normalizeBaseAsset("BNB/USDT"))
        assertEquals("BTC", BaseAssetNormalizer.normalize("BTC/USDT"))
        assertEquals("BTC", PredictSeriesResolver.normalizeBaseAsset("BTCUSDT"))
    }

    @Test
    fun matchedAssetAndHorizonResolvesSlug() {
        val resolver = PredictSeriesResolver(listOf(SeriesDescriptor("bnb-updown-5m", "BNB", 300, true)))
        val result = resolver.resolve("bnb", 300)
        assertTrue(result is SeriesLookupResult.Matched)
        assertEquals("bnb-updown-5m", (result as SeriesLookupResult.Matched).slug)
        assertEquals(300, result.intervalSeconds)
    }

    @Test
    fun bnbUsdtResolvesBnbUpdown5m() {
        val resolver = PredictSeriesResolver(catalog)
        val result = resolver.resolve("BNBUSDT", 300)
        assertTrue(result is SeriesLookupResult.Matched)
        assertEquals("bnb-updown-5m", (result as SeriesLookupResult.Matched).slug)
        assertEquals(300, result.intervalSeconds)
    }

    @Test
    fun cryptoUpDownWinsOverDefault() {
        val resolver = PredictSeriesResolver(catalog)
        val result = resolver.resolve("BNB", 300) as SeriesLookupResult.Matched
        assertEquals("bnb-updown-5m", result.slug)
    }

    @Test
    fun activeRowWinsOverInactiveRow() {
        val resolver =
            PredictSeriesResolver(
                listOf(
                    SeriesDescriptor("bnb-updown-5m-inactive", "BNB", 300, false, "CRYPTO_UP_DOWN"),
                    SeriesDescriptor("bnb-updown-5m", "BNB", 300, true, "CRYPTO_UP_DOWN"),
                ),
            )
        val result = resolver.resolve("BNB", 300) as SeriesLookupResult.Matched
        assertEquals("bnb-updown-5m", result.slug)
    }

    @Test
    fun inactiveOnlyReturnsNoActiveRound() {
        val resolver = PredictSeriesResolver(listOf(SeriesDescriptor("bnb-updown-5m-inactive", "BNB", 300, false)))
        val result = resolver.resolve("BNB", 300)
        assertTrue(result is SeriesLookupResult.NoActiveRound)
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
        val resolver = PredictSeriesResolver(listOf(SeriesDescriptor("bnb-updown-5m", "BNB", 300, true)))
        val result = resolver.resolve("BNB", 900)
        assertTrue(result is SeriesLookupResult.UnsupportedHorizon)
    }

    @Test
    fun oneMinuteAndThirtyMinuteAreUnsupportedHorizons() {
        val resolver = PredictSeriesResolver(catalog)
        assertTrue(resolver.resolve("BNB", 60) is SeriesLookupResult.UnsupportedHorizon)
        assertTrue(resolver.resolve("BNB", 1800) is SeriesLookupResult.UnsupportedHorizon)
    }

    @Test
    fun unknownSymbolIsUnsupportedAsset() {
        val resolver = PredictSeriesResolver(catalog)
        val result = resolver.resolve("DOGE", 300)
        assertTrue(result is SeriesLookupResult.UnsupportedAsset)
        assertEquals("DOGE", (result as SeriesLookupResult.UnsupportedAsset).asset)
    }
}
