package org.daemonlogic.scry.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictFunRegisteredRoundBddSpec {
    @Test
    fun `registered round resolves even when trading status is missing`() {
        val payload = """[{"marketId":"m1","status":"REGISTERED","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000,"variantData":{"priceFeedSymbol":"BNB","startPrice":473.85}}]"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L)
        assertNotNull(round)
        assertEquals("m1", round?.marketId)
        assertEquals(473.85, round?.venueStartPrice)
    }

    @Test
    fun `active status resolves`() {
        val payload = """[{"marketId":"m2","status":"ACTIVE","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000}]"""
        val client = PredictFunClient(apiKey = "test-key")
        assertNotNull(client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L))
    }

    @Test
    fun `stale round with small price error is rejected by identity`() {
        val payload = """[{"marketId":"stale","status":"REGISTERED","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","startsAt":1699999990000,"endsAt":1700000290000,"variantData":{"priceFeedSymbol":"BNB","startPrice":473.85}}]"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L, "5m")
        assertNull(round)
    }

    @Test
    fun `exact registered round with seconds encoded endsAt is accepted`() {
        val payload = """[{"marketId":"m3","status":"REGISTERED","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","startsAt":1700000000,"endsAt":1700000300,"variantData":{"priceFeedSymbol":"BNB","startPrice":473.85}}]"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L, "5m")
        assertNotNull(round)
        assertEquals("m3", round?.marketId)
        assertEquals(473.85, round?.venueStartPrice)
    }
}
