package org.daemonlogic.scry.data.network

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictFunSeriesCacheTtlBddSpec {
    @Test
    fun `fresh cache within ttl`() {
        assertTrue(PredictFunClient.isSeriesCacheFresh(1_000L, 1_000L + 100L))
    }

    @Test
    fun `stale cache past ttl`() {
        org.junit.Assert.assertFalse(
            PredictFunClient.isSeriesCacheFresh(
                1_000L,
                1_000L + PredictFunClient.SERIES_CACHE_MS + 1L,
            ),
        )
    }

    @Test
    fun `future zero and boundary timestamps are not fresh`() {
        org.junit.Assert.assertFalse(
            PredictFunClient.isSeriesCacheFresh(1_000L, 1_000L + PredictFunClient.SERIES_CACHE_MS),
        )
        org.junit.Assert.assertFalse(PredictFunClient.isSeriesCacheFresh(1_000L, 999L))
        org.junit.Assert.assertFalse(PredictFunClient.isSeriesCacheFresh(0L, 1_000L))
    }

    @Test
    fun `empty http 200 does not poison ten minute cache`() =
        runTest {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val first = client.resolveSeries("BNB", 300)
            assertTrue(first is SeriesLookupResult.UnsupportedAsset || first is SeriesLookupResult.NoActiveRound)
            val second = client.resolveSeries("BNB", 300)
            assertTrue(second is SeriesLookupResult.UnsupportedAsset || second is SeriesLookupResult.NoActiveRound)
            assertTrue(server.requestCount == 1)
            server.shutdown()
        }

    @Test
    fun `fetch failure preserves stale catalog fallback`() =
        runTest {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"slug":"bnb-updown-5m","symbol":"BNB","intervalSeconds":300,"active":true}]}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val first = client.resolveSeries("BNB", 300)
            assertTrue(first is SeriesLookupResult.Matched)
            client.seriesCacheAtMs = 0L
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
            val result = client.resolveSeries("BNB", 300)
            assertTrue(result is SeriesLookupResult.Matched)
            assertTrue(client.isSeriesCacheStale)
            server.shutdown()
        }
}
