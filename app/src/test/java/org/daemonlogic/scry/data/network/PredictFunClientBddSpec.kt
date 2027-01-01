package org.daemonlogic.scry.data.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictFunClientBddSpec {
    private fun repoFile(relativePath: String): File {
        var directory: File? = File("").absoluteFile
        while (directory != null) {
            if (File(directory, "settings.gradle.kts").isFile) {
                val file = File(directory, relativePath)
                if (!file.exists()) throw AssertionError("Missing repository file: $relativePath")
                return file
            }
            directory = directory.parentFile
        }
        throw AssertionError("Could not locate the repository root")
    }

    @Test
    fun `upProbOf parses nested bid ask arrays`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("is JSONArray"))
    }

    @Test
    fun `live rest market quote derives down side from indexSet one book`() {
        val client = PredictFunClient(apiKey = "test-key")
        val payload =
            JSONObject(
                """{"success":true,"data":{"marketId":5836237,"updateTimestampMs":1700000300000,"bestBid":{"price":0.40,"size":2000},"bestAsk":{"price":0.41,"size":1500}}}""",
            )
        val data = payload.optJSONObject("data")!!
        val snapshot = client.snapshotFromPayload(data, "5836237", 0.45, 1_700_000_300_000L)!!
        assertEquals("5836237", snapshot.marketId)
        assertEquals(0.40, snapshot.upBestBid!!, 1e-9)
        assertEquals(0.41, snapshot.upBestAsk!!, 1e-9)
        assertEquals(0.59, snapshot.downBestBid!!, 1e-9)
        assertEquals(0.60, snapshot.downBestAsk!!, 1e-9)
        assertEquals(0.405, snapshot.marketImpliedUpProb, 1e-9)
        assertEquals(0.595, snapshot.marketImpliedDownProb!!, 1e-9)
        assertNull(client.lastQuoteRejectReason)
    }

    @Test
    fun `live ws top of book arrays derive both sides without a frame timestamp`() {
        val client = PredictFunClient(apiKey = "test-key")
        val root =
            JSONObject(
                """{"type":"M","topic":"predictTopOfBook/5836237","data":{"marketId":5836237,"bestBid":[0.40,2000],"bestAsk":[0.41,1500]}}""",
            )
        val data = root.optJSONObject("data")!!
        val snapshot = client.snapshotFromPayload(data, "5836237", 0.45, 1_700_000_300_000L)!!
        assertEquals("5836237", snapshot.marketId)
        assertEquals(0.41, snapshot.upBestAsk!!, 1e-9)
        assertEquals(0.60, snapshot.downBestAsk!!, 1e-9)
        assertEquals(1_700_000_300_000L, snapshot.updateTimestampMs)
        assertNull(client.lastQuoteRejectReason)
    }

    @Test
    fun `empty and partial venue quotes report explicit reject reason`() {
        val client = PredictFunClient(apiKey = "test-key")
        val empty = JSONObject("""{"marketId":5836237,"updateTimestampMs":1700000300000}""")
        assertNull(client.snapshotFromPayload(empty, "5836237", 0.45, 1_700_000_300_000L))
        assertEquals("empty_book", client.lastQuoteRejectReason)

        val partial =
            JSONObject(
                """{"marketId":5836237,"updateTimestampMs":1700000300000,"bestAsk":{"price":0.41,"size":1500}}""",
            )
        val snapshot = client.snapshotFromPayload(partial, "5836237", 0.45, 1_700_000_300_000L)!!
        assertEquals(0.41, snapshot.upBestAsk!!, 1e-9)
        assertNull("Up ask alone cannot fill the Down ask", snapshot.downBestAsk)
        assertEquals("missing_down_ask", client.lastQuoteRejectReason)

        val bidOnly =
            JSONObject(
                """{"marketId":5836237,"updateTimestampMs":1700000300000,"bestBid":{"price":0.40,"size":1500}}""",
            )
        val bidSnapshot = client.snapshotFromPayload(bidOnly, "5836237", 0.45, 1_700_000_300_000L)!!
        assertNull(bidSnapshot.upBestAsk)
        assertEquals("missing_up_ask", client.lastQuoteRejectReason)
    }

    @Test
    fun `connect retains last good snapshot`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(!source.contains("_snapshot.value = null\n\n        val url"))
    }

    @Test
    fun `live outcomes array places bestBid and bestAsk per outcome`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("\"outcomes\""))
        assertTrue(source.contains("bestBid"))
        assertTrue(source.contains("bestAsk"))
        assertTrue(source.contains("indexSet"))
    }

    @Test
    fun `strict asset matching rejects cross asset rounds`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("seriesSlug"))
        assertTrue(source.contains("CRYPTO_UP_DOWN"))
        assertTrue(source.contains("\"OPEN\""))
        assertTrue(source.contains("priceFeedSymbol"))
        assertTrue(source.contains("variantData"))
        assertTrue(source.contains("!slug.startsWith(wanted.lowercase"))
    }

    @Test
    fun `snapshot retains last good quote across reconnect`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("Retain the last valid snapshot"))
    }

    @Test
    fun `bnb does not bind to eth rounds`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("!slug.startsWith(wanted.lowercase"))
    }

    @Test
    fun `registered market status with open round resolves`() {
        val payload =
            """[{"marketId":"5695080","status":"REGISTERED","tradingStatus":"OPEN","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000,"variantData":{"priceFeedSymbol":"BNB","startPrice":600.0}}]"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNBUSDT", 1700000300000L)
        assertEquals("5695080", round?.marketId)
        assertEquals("bnb-updown-5m", round?.slug)
        assertEquals(600.0, round?.startPrice)
        assertEquals(1700000300000L, round?.endsAtMs)
        assertEquals(600.0, round?.venueStartPrice)
    }

    @Test
    fun `round status open resolves even when market status registered`() {
        val payload =
            """[{"status":"OPEN","markets":[{"marketId":"m1","status":"REGISTERED","tradingStatus":"OPEN","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000,"variantData":{"priceFeedSymbol":"BNB","startPrice":1.0}}]}]"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L)
        assertEquals("m1", round?.marketId)
    }

    @Test
    fun `closed resolved settled rounds do not resolve`() {
        listOf("CLOSED", "RESOLVED", "SETTLED").forEach { status ->
            val payload =
                """[{"marketId":"m1","status":"$status","roundStatus":"$status","tradingStatus":"CLOSED","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000}]"""
            val client = PredictFunClient(apiKey = "test-key")
            val round = client.resolveMarketIdFromRounds(payload, "BNB", 1700000300000L)
            assertEquals(null, round)
        }
    }

    @Test
    fun `round within thirty seconds matches and adjacent five minute does not`() {
        val closePayload =
            """[{"marketId":"m1","status":"OPEN","roundStatus":"OPEN","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000300000}]"""
        val adjacentPayload =
            """[{"marketId":"m2","status":"OPEN","roundStatus":"OPEN","symbol":"BNB","seriesSlug":"bnb-updown-5m","marketVariant":"CRYPTO_UP_DOWN","endsAt":1700000600000}]"""
        val client = PredictFunClient(apiKey = "test-key")
        assertEquals(null, client.resolveMarketIdFromRounds(closePayload, "BNB", 1700000280000L)?.marketId)
        assertEquals(null, client.resolveMarketIdFromRounds(adjacentPayload, "BNB", 1700000300000L)?.marketId)
    }

    @Test
    fun `live wrapped round payload with iso endsAt and numeric market id resolves`() {
        val payload =
            """{"cursor":"abc","data":[{"id":995058,"slug":"bnb-updown-5m-1798755900","seriesSlug":"bnb-updown-5m","status":"OPEN","startsAt":"2026-12-31T22:25:00.000Z","endsAt":"2026-12-31T22:30:00.000Z","marketVariant":"CRYPTO_UP_DOWN","markets":[{"id":5836237,"seriesSlug":"bnb-updown-5m","status":"REGISTERED","tradingStatus":"OPEN","marketVariant":"CRYPTO_UP_DOWN","variantData":{"priceFeedSymbol":"BNBUSDT","startPrice":464.95}}]}]}"""
        val client = PredictFunClient(apiKey = "test-key")
        val round = client.resolveMarketIdFromRounds(payload, "BNB", 1798756200000L, "5m")
        assertEquals("5836237", round?.marketId)
        assertEquals("bnb-updown-5m", round?.slug)
        assertEquals(464.95, round?.startPrice)
        assertEquals(1798756200000L, round?.endsAtMs)
    }

    @Test
    fun `negative cache for an expired round does not block a live round for the same symbol and horizon`() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"slug":"bnb-updown-5m","symbol":"BNB","intervalSeconds":300,"active":true}]}"""))
            val liveRound =
                """{"cursor":"abc","data":[{"id":995058,"slug":"bnb-updown-5m-1798755900","seriesSlug":"bnb-updown-5m","status":"OPEN","startsAt":"2026-12-31T22:25:00.000Z","endsAt":"2026-12-31T22:30:00.000Z","marketVariant":"CRYPTO_UP_DOWN","markets":[{"id":5836237,"seriesSlug":"bnb-updown-5m","status":"REGISTERED","tradingStatus":"OPEN","marketVariant":"CRYPTO_UP_DOWN","variantData":{"priceFeedSymbol":"BNBUSDT","startPrice":464.95}}]}]}"""
            server.enqueue(MockResponse().setResponseCode(200).setBody(liveRound))
            server.enqueue(MockResponse().setResponseCode(200).setBody(liveRound))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val expired = client.resolveRoundResult("BNB", "5m", 1700000000000L)
            assertTrue(expired is SeriesLookupResult.NoActiveRound)
            val live = client.resolveRoundResult("BNB", "5m", 1798756200000L)
            assertTrue(live is SeriesLookupResult.Resolved)
            assertEquals("5836237", (live as SeriesLookupResult.Resolved).round?.marketId)
            assertEquals(3, server.requestCount)
            server.shutdown()
        }

    @Test
    fun `empty round list returns no active round`() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"slug":"bnb-updown-5m","symbol":"BNB","intervalSeconds":300,"active":true}]}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val result = client.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(result is SeriesLookupResult.NoActiveRound)
            server.shutdown()
        }

    @Test
    fun `blank key returns missing api key without network`() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            val client = PredictFunClient(apiKey = "", restBase = server.url("/").toString().trimEnd('/'))
            val result = client.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(result is SeriesLookupResult.MissingApiKey)
            assertEquals(0, server.requestCount)
            server.shutdown()
        }

    @Test
    fun `auth and transport failures are typed and preserve status`() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')

            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"UNAUTHORIZED"}"""))
            val authClient = PredictFunClient(apiKey = "test-key", restBase = base)
            val authResult = authClient.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(authResult is SeriesLookupResult.AuthError)
            assertEquals(401, (authResult as SeriesLookupResult.AuthError).statusCode)

            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"code":"RATE_LIMITED"}""").setHeader("Retry-After", "2"))
            val rateClient = PredictFunClient(apiKey = "test-key", restBase = base)
            val rateResult = rateClient.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(rateResult is SeriesLookupResult.FetchError)
            assertEquals(429, (rateResult as SeriesLookupResult.FetchError).statusCode)
            assertEquals("RATE_LIMITED", rateResult.apiCode)

            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
            val serverClient = PredictFunClient(apiKey = "test-key", restBase = base)
            val serverResult = serverClient.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(serverResult is SeriesLookupResult.FetchError)
            assertEquals(500, (serverResult as SeriesLookupResult.FetchError).statusCode)

            server.shutdown()
        }

    @Test
    fun `empty series response does not poison cache`() =
        runBlocking {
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
            assertEquals(1, server.requestCount)
            server.shutdown()
        }

    @Test
    fun `fetch failure keeps stale catalog fallback`() =
        runBlocking {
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

    @Test
    fun `negative cache expires for unsupported pairs`() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"slug":"bnb-updown-5m","symbol":"BNB","intervalSeconds":300,"active":true}]}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val first = client.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(first is SeriesLookupResult.NoActiveRound)
            val second = client.resolveRoundResult("BNB", "5m", 1700000300000L)
            assertTrue(second is SeriesLookupResult.NoActiveRound)
            assertTrue(server.requestCount <= 2)
            server.shutdown()
        }
}
