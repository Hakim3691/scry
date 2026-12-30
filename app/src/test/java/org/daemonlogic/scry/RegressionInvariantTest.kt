package org.daemonlogic.scry

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.local.CandleDao
import org.daemonlogic.scry.data.local.CandleEntity
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.daemonlogic.scry.domain.resolveDisplayNetEdge
import org.daemonlogic.scry.ui.components.friendlyGateReason
import org.daemonlogic.scry.ui.components.resolveDecisionStripMarketOdds
import org.daemonlogic.scry.ui.viewmodel.PREDICT_MARKET_QUOTE_TTL_MS
import org.daemonlogic.scry.ui.viewmodel.PredictionUiState
import org.daemonlogic.scry.ui.viewmodel.freshBoundMarketOdds
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Behavioral regression guard for the 2026-12-30 audit.
 *
 * Covers real fakes, clock, cache, parser inputs, and state-machine transitions:
 * warm-launch cache hits, delta-only kline fetches, single-flight coalescing,
 * unbound/expired quote gating, side identity on extreme books, and the earlier
 * 17:10 settlement / gate-highlight invariants.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RegressionInvariantTest {
    private class FakeCandleDao : CandleDao {
        private val store = linkedMapOf<String, CandleEntity>()
        var insertCalls: Int = 0

        fun seed(candles: List<CandleEntity>) {
            candles.forEach { store[it.id] = it }
        }

        override suspend fun getCandles(
            symbol: String,
            interval: String,
        ): List<CandleEntity> =
            store.values
                .filter { it.symbol == symbol && it.interval == interval }
                .sortedBy { it.openTimeUtcMs }

        override suspend fun getLatestFetchedAtMs(
            symbol: String,
            interval: String,
        ): Long? = getCandles(symbol, interval).maxOfOrNull { it.fetchedAtMs }

        override suspend fun insertCandles(candles: List<CandleEntity>) {
            insertCalls++
            candles.forEach { store[it.id] = it }
        }

        override suspend fun snapshotCandles(): List<CandleEntity> = store.values.toList()

        override suspend fun clearCandles(
            symbol: String,
            interval: String,
        ) {
            store.entries.removeAll { it.value.symbol == symbol && it.value.interval == interval }
        }
    }

    private class FakeBinanceClient(
        private val now: () -> Long,
        dao: CandleDao? = null,
    ) : ResilientBinanceClient(candleDao = dao, clock = now) {
        val paths: MutableList<String> = mutableListOf()
        var delayMs: Long = 0L
        var failForwardDeltaRequests: Int = 0

        override suspend fun getJsonArray(path: String): JSONArray {
            paths += path
            if (path.contains("startTime=") && failForwardDeltaRequests > 0) {
                failForwardDeltaRequests--
                throw IOException("simulated forward delta failure")
            }
            if (delayMs > 0L) delay(delayMs)
            val interval = path.substringAfter("interval=").substringBefore("&")
            val limit = path.substringAfter("limit=").substringBefore("&").toIntOrNull() ?: 100
            val startTime = path.substringAfter("startTime=", "").substringBefore("&").toLongOrNull()
            val endTime = path.substringAfter("endTime=", "").substringBefore("&").toLongOrNull()
            val step = stepMs(interval)
            val lastOpen = (endTime?.let { it / step * step }) ?: (now() / step * step)
            val baseOpen = startTime ?: (lastOpen - (limit - 1) * step)
            val array = JSONArray()
            for (i in 0 until limit) {
                val openTime = baseOpen + i * step
                val close = 100.0 + i * 0.1
                array.put(
                    JSONArray().apply {
                        put(openTime)
                        put(close - 0.05)
                        put(close + 0.1)
                        put(close - 0.1)
                        put(close)
                        put(10.0)
                        put(openTime + step - 1L)
                        put(1_000.0)
                        put(5)
                        put(5.0)
                        put(400.0)
                        put(0.0)
                    },
                )
            }
            return array
        }

        private fun stepMs(interval: String): Long =
            when (interval) {
                "5m" -> 300_000L
                "15m" -> 900_000L
                "30m" -> 1_800_000L
                "1h" -> 3_600_000L
                else -> 60_000L
            }
    }

    private fun candle(
        symbol: String,
        interval: String,
        openTime: Long,
        fetchedAt: Long,
        stepMs: Long = 60_000L,
    ): CandleEntity =
        CandleEntity(
            id = "$symbol|$interval|$openTime",
            symbol = symbol,
            interval = interval,
            openTimeUtcMs = openTime,
            closeTimeUtcMs = openTime + stepMs - 1L,
            open = 100.0,
            high = 100.1,
            low = 99.9,
            close = 100.0,
            volume = 10.0,
            quoteVolume = 1_000.0,
            fetchedAtMs = fetchedAt,
        )

    @Test
    fun `warm launch cache hit skips full klines backfill`() =
        runBlocking {
            val now = 1_700_000_000_000L / 60_000L * 60_000L
            val dao = FakeCandleDao()
            val step = 60_000L
            val lastOpen = now - step
            dao.seed(
                (0 until 200).map { i ->
                    candle("BNB", "1m", lastOpen - (199 - i) * step, fetchedAt = now - 5_000L)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val result = client.fetchKlines("BNB", "1m", 200)

            assertEquals("A fresh cache must make zero network requests", 0, client.paths.size)
            assertEquals(200, result.size)
            assertEquals(lastOpen, result.last().openTime)
        }

    @Test
    fun `stale cache fetches only the missing delta bars`() =
        runBlocking {
            val now = 1_700_000_000_000L / 60_000L * 60_000L
            val dao = FakeCandleDao()
            val step = 60_000L
            val lastOpen = now - 2 * step
            dao.seed(
                (0 until 200).map { i ->
                    candle("BNB", "1m", lastOpen - (199 - i) * step, fetchedAt = now - 2 * step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val result = client.fetchKlines("BNB", "1m", 200)

            assertEquals("Only one delta request is allowed", 1, client.paths.size)
            val path = client.paths.single()
            assertTrue("Delta must start at the newest cached bar: $path", path.contains("startTime=$lastOpen"))
            assertTrue("Delta must request only the missing bars, not the full series: $path", !path.contains("limit=200"))
            assertEquals(now, result.last().openTime)
        }

    @Test
    fun `concurrent coin switch kline requests coalesce under single flight`() =
        runBlocking {
            val now = 1_700_000_000_000L / 60_000L * 60_000L
            val dao = FakeCandleDao()
            val client = FakeBinanceClient({ now }, dao)
            client.delayMs = 40L

            val results =
                coroutineScope {
                    listOf(
                        async { client.fetchKlines("BNB", "1m", 200) },
                        async { client.fetchKlines("BNB", "1m", 200) },
                    ).awaitAll()
                }

            assertEquals("Concurrent callers must share one fetch", 1, client.paths.size)
            assertTrue(results.all { it.size == 200 })
        }

    @Test
    fun `an old newest bar is stale even when its fetchedAt is recent`() =
        runBlocking {
            val now = 1_700_000_000_000L / 60_000L * 60_000L
            val dao = FakeCandleDao()
            val step = 60_000L
            val lastOpen = now - 3 * step
            dao.seed(
                (0 until 200).map { i ->
                    candle("BNB", "1m", lastOpen - (199 - i) * step, fetchedAt = now - 5_000L)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val result = client.fetchKlines("BNB", "1m", 200)

            assertEquals("An old newest bar must not be served as fresh", 1, client.paths.size)
            assertTrue(client.paths.single().contains("startTime=$lastOpen"))
            assertEquals(now, result.last().openTime)
        }

    @Test
    fun `older refreshed rows cannot make a stale newest row look fresh`() =
        runBlocking {
            val now = 1_700_000_000_000L / 60_000L * 60_000L
            val dao = FakeCandleDao()
            val step = 60_000L
            val lastOpen = now - step
            dao.seed(
                (0 until 200).map { i ->
                    val open = lastOpen - (199 - i) * step
                    val fetchedAt = if (i == 0) now - 1_000L else now - 2 * step
                    candle("BNB", "1m", open, fetchedAt)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val result = client.fetchKlines("BNB", "1m", 200)

            assertEquals("A refreshed older row must not hide a stale newest row", 1, client.paths.size)
            assertTrue(client.paths.single().contains("startTime=$lastOpen"))
            assertEquals(now, result.last().openTime)
        }

    @Test
    fun `warm calibration history returns the exact window without duplicates`() =
        runBlocking {
            val now = 1_700_000_100_000L
            val step = 300_000L
            val dao = FakeCandleDao()
            val windowStart = now - 10 * step
            val expected = (0..10).map { i -> windowStart + i * step }
            dao.seed(
                expected.map { open ->
                    candle("BNB", "5m", open, fetchedAt = now - 1_000L, stepMs = step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val history = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 1000)

            assertEquals("Covered fresh history must not hit the network", 0, client.paths.size)
            assertEquals(expected, history.map { it.openTime })
            assertEquals("History must not contain duplicate bars", history.size, history.map { it.openTime }.distinct().size)
        }

    @Test
    fun `history freshness uses the newest bar and fetches only the missing forward bar`() =
        runBlocking {
            val now = 1_700_000_100_000L
            val step = 300_000L
            val dao = FakeCandleDao()
            val windowStart = now - 10 * step
            val oldestOpen = now - step
            dao.seed(
                (0 until 10).map { i ->
                    val open = windowStart + i * step
                    val fetchedAt = if (i == 0) now - 1_000L else now - step
                    candle("BNB", "5m", open, fetchedAt = fetchedAt, stepMs = step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val history = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 1000)

            assertEquals("A stale newest row must fetch one forward delta", 1, client.paths.size)
            assertTrue("Delta must start at the newest cached bar", client.paths.single().contains("startTime=$oldestOpen"))
            assertEquals(now, history.last().openTime)
            assertEquals(11, history.size)
            assertEquals(history.size, history.map { it.openTime }.distinct().size)
        }

    @Test
    fun `missing older history pages are backfilled without refetching recent bars`() =
        runBlocking {
            val now = 1_700_000_100_000L
            val step = 300_000L
            val dao = FakeCandleDao()
            val windowStart = now - 10 * step
            val cached = (7..10).map { i -> windowStart + i * step }
            dao.seed(
                cached.map { open ->
                    candle("BNB", "5m", open, fetchedAt = now - 1_000L, stepMs = step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)

            val history = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 5)

            assertEquals("Only the missing older pages are requested", 2, client.paths.size)
            assertTrue(client.paths.all { it.contains("endTime=") && it.contains("limit=5") })
            assertTrue("Backfill must not request a forward delta", client.paths.none { it.contains("startTime=") })
            val expected = (0..10).map { i -> windowStart + i * step }
            assertEquals(expected, history.map { it.openTime })
            assertEquals(history.size, history.map { it.openTime }.distinct().size)

            val again = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 5)
            assertEquals("Backfilled history must hit cache on the next call", 2, client.paths.size)
            assertEquals(expected, again.map { it.openTime })
        }

    @Test
    fun `failed forward delta stays stale and retries on the next history call`() =
        runBlocking {
            val now = 1_700_000_100_000L
            val step = 300_000L
            val dao = FakeCandleDao()
            val windowStart = now - 10 * step
            val cached = (7..9).map { i -> windowStart + i * step }
            dao.seed(
                cached.map { open ->
                    candle("BNB", "5m", open, fetchedAt = now - 2 * step, stepMs = step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)
            client.failForwardDeltaRequests = 1

            val first = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 5)

            assertEquals("Two backfill pages plus one failed forward delta", 3, client.paths.size)
            assertEquals(2, client.paths.count { it.contains("endTime=") })
            assertEquals(1, client.paths.count { it.contains("startTime=") })
            val before = (0..9).map { i -> windowStart + i * step }
            assertEquals(before, first.map { it.openTime })
            assertTrue("A failed forward delta must not return the missing current bar", first.none { it.openTime == now })

            val second = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 5)

            assertEquals("The next call must retry only the forward delta", 4, client.paths.size)
            assertEquals(2, client.paths.count { it.contains("endTime=") })
            assertEquals(2, client.paths.count { it.contains("startTime=") })
            val after = (0..10).map { i -> windowStart + i * step }
            assertEquals(after, second.map { it.openTime })

            val third = client.fetchKlineHistory("BNB", "5m", windowStart, maxPages = 8, pageSize = 5)
            assertEquals("A successful retry must refresh the cache", 4, client.paths.size)
            assertEquals(after, third.map { it.openTime })
        }

    @Test
    fun `unbound expired and partial quotes never produce live odds or net edge`() {
        val base =
            PredictionUiState(
                selectedSymbol = "BNB",
                predictionMarketId = "round-1",
                predictionMarketSymbol = "BNB",
                predictionMarketRoundEndMs = 1_700_000_300_000L,
                predictionMarketHorizon = "5m",
                predictionMarketConnected = true,
                predictionMarketFetchedAtEpochMs = 100_000L,
                marketImpliedUpProb = 0.935,
                marketImpliedDownProb = 0.065,
            )
        val roundEnd = 1_700_000_300_000L
        val fresh = base.freshBoundMarketOdds("BNB", "5m", roundEnd, nowMs = 100_000L + 5_000L)
        assertEquals(0.935, fresh.first!!, 1e-9)
        assertEquals(0.065, fresh.second!!, 1e-9)

        val expired =
            base.freshBoundMarketOdds(
                "BNB",
                "5m",
                roundEnd,
                nowMs = 100_000L + PREDICT_MARKET_QUOTE_TTL_MS + 1L,
            )
        assertNull("Expired quotes must not be LIVE", expired.first)
        assertNull(expired.second)

        val atBoundary =
            base.freshBoundMarketOdds(
                "BNB",
                "5m",
                roundEnd,
                nowMs = 100_000L + PREDICT_MARKET_QUOTE_TTL_MS,
            )
        assertNull("A quote at the TTL boundary must not be LIVE", atBoundary.first)
        assertNull(atBoundary.second)

        val future =
            base
                .copy(predictionMarketFetchedAtEpochMs = 105_000L)
                .freshBoundMarketOdds("BNB", "5m", roundEnd, nowMs = 100_000L)
        assertNull("A future timestamp must not be LIVE", future.first)
        assertNull(future.second)

        val partial = base.copy(marketImpliedDownProb = null).freshBoundMarketOdds("BNB", "5m", roundEnd, 100_000L)
        assertNull("Single-sided quotes must not be LIVE", partial.first)
        assertNull(partial.second)

        assertNull(base.copy(predictionMarketRoundEndMs = roundEnd + 300_000L).freshBoundMarketOdds("BNB", "5m", roundEnd, 100_000L).first)
        assertNull(base.copy(predictionMarketSymbol = "ETH").freshBoundMarketOdds("BNB", "5m", roundEnd, 100_000L).first)
        assertNull(base.copy(predictionMarketHorizon = "15m").freshBoundMarketOdds("BNB", "5m", roundEnd, 100_000L).first)
        assertNull(base.copy(predictionMarketConnected = false).freshBoundMarketOdds("BNB", "5m", roundEnd, 100_000L).first)

        assertNull("Unbound net edge must be unavailable", resolveDisplayNetEdge(0.2938, null, null))
        assertNull("Partial net edge must be unavailable", resolveDisplayNetEdge(0.2938, 0.935, null))
        assertEquals(0.2938, resolveDisplayNetEdge(0.2938, 0.935, 0.065)!!, 1e-9)
    }

    @Test
    fun `single sided live strip falls back to recorded quote or stays unbound`() {
        val unbound = resolveDecisionStripMarketOdds(0.935, null, null)
        assertNull(unbound.first)
        assertNull(unbound.second)

        val recorded = resolveDecisionStripMarketOdds(0.935, null, 0.44)
        assertEquals(0.44, recorded.first!!, 1e-9)
        assertEquals(0.56, recorded.second!!, 1e-9)
        assertFalse(recorded.first == 0.52 && recorded.second == 0.48)
    }

    @Test
    fun `extreme inverted outcome book preserves up and down side identity`() {
        val client = PredictFunClient(apiKey = "test-key")
        val payload =
            JSONObject(
                """
                {
                  "marketId": "round-1",
                  "status": "OPEN",
                  "updateTimestampMs": 1700000000000,
                  "outcomes": [
                    {"name": "Down", "indexSet": 2, "bestBid": 0.064, "bestAsk": 0.065},
                    {"name": "Up", "indexSet": 1, "bestBid": 0.934, "bestAsk": 0.935}
                  ]
                }
                """.trimIndent(),
            )
        val snapshot = client.snapshotFromPayload(payload, "fallback", 0.4532, 1_700_000_000_000L)!!
        assertEquals(0.935, snapshot.upBestAsk!!, 1e-9)
        assertEquals(0.065, snapshot.downBestAsk!!, 1e-9)
        assertTrue("Up side must not be overwritten by the Down outcome", snapshot.marketImpliedUpProb > 0.9)
        assertTrue("Down side must stay on the Down outcome", (snapshot.marketImpliedDownProb ?: 0.0) < 0.1)
    }

    @Test
    fun `yes no outcomes and top level yesAsk noAsk keep side identity`() {
        val client = PredictFunClient(apiKey = "test-key")
        val outcomes =
            JSONObject(
                """
                {
                  "marketId": "round-2",
                  "status": "OPEN",
                  "outcomes": [
                    {"name": "No", "indexSet": 1, "bestBid": 0.064, "bestAsk": 0.065},
                    {"name": "Yes", "indexSet": 2, "bestBid": 0.934, "bestAsk": 0.935}
                  ]
                }
                """.trimIndent(),
            )
        val fromOutcomes = client.snapshotFromPayload(outcomes, "fallback", 0.5, 1_700_000_000_000L)!!
        assertEquals(0.935, fromOutcomes.upBestAsk!!, 1e-9)
        assertEquals(0.065, fromOutcomes.downBestAsk!!, 1e-9)

        val topLevel =
            JSONObject("""{"marketId":"round-3","yesAsk":0.935,"noAsk":0.065}""")
        val fromTop = client.snapshotFromPayload(topLevel, "fallback", 0.5, 1_700_000_000_000L)!!
        assertEquals(0.935, fromTop.upBestAsk!!, 1e-9)
        assertEquals(0.065, fromTop.downBestAsk!!, 1e-9)
    }

    @Test
    fun `previously fixed 1710 settlement and gate highlight invariants remain intact`() {
        val settled =
            PredictionTelemetryCalculator.settledTelemetry(
                basePrice = 100.0,
                predictedPrice = 100.0,
                upperBound = 102.0,
                lowerBound = 98.0,
                storedPUp = 0.75,
                realizedPrice = 103.0,
                realizedVenuePrice = 104.0,
                venuePriceToBeat = 105.0,
            )
        assertEquals(0.5625, settled!!.brierContribution, 1e-9)
        assertEquals("DOWN", PredictionTelemetryCalculator.actualDirection(104.0, 105.0))

        assertEquals("Ready", friendlyGateReason("TRADE"))
        assertEquals("Range too wide", friendlyGateReason("WIDE CONE"))
        assertFalse("A non-Ready gate must never highlight a side", friendlyGateReason("WIDE CONE") == "Ready")
    }
}
