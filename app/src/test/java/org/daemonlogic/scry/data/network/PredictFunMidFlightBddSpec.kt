package org.daemonlogic.scry.data.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictFunMidFlightBddSpec {
    @Test
    fun `same lookup key is not stale`() {
        val client = PredictFunClient()
        client.activeLookupKey = "BTCUSDT|5m|1000"
        assertFalse(client.isLookupStale("BTCUSDT|5m|1000"))
    }

    @Test
    fun `changed lookup key is stale`() {
        val client = PredictFunClient()
        client.activeLookupKey = "BTCUSDT|5m|1000"
        assertTrue(client.isLookupStale("ETHUSDT|15m|2000"))
    }
}
