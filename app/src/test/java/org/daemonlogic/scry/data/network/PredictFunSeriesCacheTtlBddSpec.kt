package org.daemonlogic.scry.data.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictFunSeriesCacheTtlBddSpec {
    @Test
    fun `fresh cache within ttl`() {
        assertTrue(PredictFunClient.isSeriesCacheFresh(1_000L, 1_000L + 100L))
    }

    @Test
    fun `stale cache past ttl`() {
        assertFalse(
            PredictFunClient.isSeriesCacheFresh(
                1_000L,
                1_000L + PredictFunClient.SERIES_CACHE_MS + 1L,
            ),
        )
    }
}
