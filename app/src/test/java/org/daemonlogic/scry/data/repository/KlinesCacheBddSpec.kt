package org.daemonlogic.scry.data.repository

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class KlinesCacheBddSpec {
    @Test
    fun `null dao returns empty and not fresh`() =
        runTest {
            val cache = KlinesCache(null)
            assertTrue(cache.getKlines("BTCUSDT", "1m").isEmpty())
            assertTrue(!cache.isFresh(null, 1000L, 60_000L))
        }

    @Test
    fun `freshness rejects future and boundary fetched timestamps`() {
        val cache = KlinesCache(null)
        assertTrue(cache.isFresh(1_000L, 1_001L, 60_000L))
        assertTrue(!cache.isFresh(1_000L, 999L, 60_000L))
        assertTrue(!cache.isFresh(1_000L, 1_000L + 60_000L, 60_000L))
    }
}
