package org.daemonlogic.scry

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.local.CandleDao
import org.daemonlogic.scry.data.local.CandleEntity
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.daemonlogic.scry.domain.SpotTickGuard
import org.daemonlogic.scry.domain.resolveDisplayNetEdge
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.friendlyGateReason
import org.daemonlogic.scry.ui.components.resolveCrosshairPrediction
import org.daemonlogic.scry.ui.components.resolveDecisionStripMarketOdds
import org.daemonlogic.scry.ui.components.resolveReadoutPriceToBeat
import org.daemonlogic.scry.ui.components.resolveReadoutTimestamp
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
    fun `warm reload at full history page budget skips older page backfill`() =
        runBlocking {
            val step = 300_000L
            var now = 1_700_000_100_000L
            val dao = FakeCandleDao()
            val pageSize = 5
            val maxPages = 2
            val maxWindowBars = maxPages * pageSize
            val cached = (0 until maxWindowBars).map { i -> now - (maxWindowBars - 1 - i) * step }
            dao.seed(
                cached.map { open ->
                    candle("BNB", "5m", open, fetchedAt = now - 1_000L, stepMs = step)
                },
            )
            val client = FakeBinanceClient({ now }, dao)
            val deepWindowStart = now - 100 * step

            val first = client.fetchKlineHistory("BNB", "5m", deepWindowStart, maxPages = maxPages, pageSize = pageSize)

            assertEquals(
                "A full history page budget must suppress another multi-page older backfill",
                0,
                client.paths.size,
            )
            assertEquals(maxWindowBars, first.size)

            now += 6 * 60_000L
            val second = client.fetchKlineHistory("BNB", "5m", deepWindowStart, maxPages = maxPages, pageSize = pageSize)

            assertEquals("A stale reload must fetch only the forward delta", 1, client.paths.size)
            assertTrue(client.paths.single().contains("startTime="))
            assertTrue("Older endTime pages must not be fetched again", client.paths.none { it.contains("endTime=") })
            assertTrue(second.isNotEmpty())
        }

    @Test
    fun `crosshair readout follows the active header round unless historical row is locked`() {
        val roundEnd = 1_700_000_300_000L
        val active =
            PredictionEntity(
                id = "active-5m",
                symbol = "BNBUSDT",
                horizonId = "5m",
                horizonLabel = "5 Minutes",
                modelType = "Test",
                minutes = 5,
                issuedTimestamp = 1_700_000_010_000L,
                targetTimestamp = roundEnd,
                basePrice = 457.70,
                predictedPrice = 457.80,
                upperBound = 458.0,
                lowerBound = 457.5,
                muK = 0.0,
                muP = 0.0,
                muAlpha = 0.0,
                settled = false,
                venuePriceToBeat = 457.95,
            )
        val historical =
            PredictionEntity(
                id = "old-5m",
                symbol = "BNBUSDT",
                horizonId = "5m",
                horizonLabel = "5 Minutes",
                modelType = "Test",
                minutes = 5,
                issuedTimestamp = 1_699_999_000_000L,
                targetTimestamp = 1_699_999_300_000L,
                basePrice = 450.0,
                predictedPrice = 451.0,
                upperBound = 452.0,
                lowerBound = 449.0,
                muK = 0.0,
                muP = 0.0,
                muAlpha = 0.0,
                settled = true,
                realizedPrice = 451.0,
                venuePriceToBeat = 455.0,
            )
        val rows = listOf(active, historical)

        val liveReadout = resolveCrosshairPrediction(rows, active, selectedId = "old-5m", isHistoricalLocked = false)

        assertEquals("Live readout must stay bound to the active header row", active, liveReadout)
        assertEquals(457.95, resolveReadoutPriceToBeat(active, null, isHistoricalLocked = false)!!, 1e-9)
        assertEquals(roundEnd, resolveReadoutTimestamp(active, null, isHistoricalLocked = false))

        val lockedReadout = resolveCrosshairPrediction(rows, active, selectedId = "old-5m", isHistoricalLocked = true)
        val snapshot = historical.toSettlementSnapshot()

        assertEquals("Only a locked historical selection moves the readout row", historical, lockedReadout)
        assertEquals(455.0, resolveReadoutPriceToBeat(historical, snapshot, isHistoricalLocked = true)!!, 1e-9)
        assertEquals(1_699_999_300_000L, resolveReadoutTimestamp(historical, snapshot, isHistoricalLocked = true))
    }

    @Test
    fun `spot tick guard rejects single spike and out of order ticks but confirms momentum`() {
        val guard = SpotTickGuard()
        val t0 = 1_700_000_000_000L

        assertTrue(guard.accept(457.25, t0, t0).accepted)
        val spike = guard.accept(460.60, t0 + 1_000L, t0 + 1_000L)
        assertFalse("A +$3.35 single-tick spike must be rejected", spike.accepted)
        assertEquals("outlier_rejected", spike.reason)
        assertEquals(457.25, spike.price!!, 1e-9)

        val recovered = guard.accept(457.80, t0 + 5_000L, t0 + 5_000L)
        assertTrue(recovered.accepted)
        assertEquals(457.80, recovered.price!!, 1e-9)

        val outOfOrder = guard.accept(457.90, t0 + 4_000L, t0 + 6_000L)
        assertFalse(outOfOrder.accepted)
        assertEquals("out_of_order", outOfOrder.reason)
        assertEquals(457.80, outOfOrder.price!!, 1e-9)

        val firstFast = guard.accept(461.00, t0 + 7_000L, t0 + 7_000L)
        assertFalse("A fast move waits for confirmation", firstFast.accepted)
        val confirmed = guard.accept(461.10, t0 + 8_000L, t0 + 8_000L)
        assertTrue("A confirmed fast move must not stay frozen", confirmed.accepted)
        assertEquals("momentum_confirmed", confirmed.reason)
        assertEquals(461.10, confirmed.price!!, 1e-9)
    }

    @Test
    fun `stream ingest rejects spike aggTrade payload and keeps the last accepted spot`() {
        var now = 1_700_000_000_000L
        val manager = BinanceWebSocketManager(clock = { now })
        val agg1 =
            JSONObject(
                """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"457.25","q":"1.0","T":$now,"a":1,"m":false}}""",
            )
        manager.ingestStreamMessage(agg1.toString())

        now += 1_000L
        val spike =
            JSONObject(
                """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"460.60","q":"1.0","T":$now,"a":2,"m":false}}""",
            )
        manager.ingestStreamMessage(spike.toString())
        val depth =
            JSONObject(
                """{"stream":"bnbusdt@depth20@100ms","data":{"s":"BNBUSDT","bids":[["457.24","1.0"]],"asks":[["457.26","1.0"]]}}""",
            )
        manager.ingestStreamMessage(depth.toString())

        assertEquals(457.25, manager.telemetryFlow.value?.spotPrice!!, 1e-9)

        now += 4_000L
        val normal =
            JSONObject(
                """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"457.80","q":"1.0","T":$now,"a":3,"m":false}}""",
            )
        manager.ingestStreamMessage(normal.toString())
        manager.ingestStreamMessage(depth.toString())

        assertEquals(457.80, manager.telemetryFlow.value?.spotPrice!!, 1e-9)
    }

    @Test
    fun `symbol switch resets spot guard and accepts new symbol first tick immediately`() {
        var now = 1_700_000_000_000L
        val manager = BinanceWebSocketManager(clock = { now })
        manager.beginStreamForSymbol("BNBUSDT")
        manager.ingestStreamMessage(
            """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"457.25","q":"1.0","T":$now,"a":1,"m":false}}""",
        )
        now += 1_000L
        manager.ingestStreamMessage(
            """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"460.60","q":"1.0","T":$now,"a":2,"m":false}}""",
        )
        manager.ingestStreamMessage(
            """{"stream":"bnbusdt@depth20@100ms","data":{"s":"BNBUSDT","bids":[["457.24","1.0"]],"asks":[["457.26","1.0"]]}}""",
        )
        assertEquals(457.25, manager.telemetryFlow.value?.spotPrice!!, 1e-9)

        // Switching coins must reset the guard so the new price scale is not an outlier.
        now += 1_000L
        manager.beginStreamForSymbol("BTCUSDT")
        manager.ingestStreamMessage(
            """{"stream":"btcusdt@aggTrade","data":{"e":"aggTrade","s":"BTCUSDT","p":"90000.00","q":"0.01","T":$now,"a":3,"m":false}}""",
        )
        manager.ingestStreamMessage(
            """{"stream":"btcusdt@depth20@100ms","data":{"s":"BTCUSDT","bids":[["89999.00","1.0"]],"asks":[["90001.00","1.0"]]}}""",
        )
        assertEquals(90000.00, manager.telemetryFlow.value?.spotPrice!!, 1e-9)
        assertEquals("BTCUSDT", manager.telemetryFlow.value?.symbol)

        // The reset guard must still reject a single outlier tick on the new symbol.
        now += 1_000L
        manager.ingestStreamMessage(
            """{"stream":"btcusdt@aggTrade","data":{"e":"aggTrade","s":"BTCUSDT","p":"90600.00","q":"0.01","T":$now,"a":4,"m":false}}""",
        )
        // A late frame from the old symbol must not move the new symbol's spot.
        manager.ingestStreamMessage(
            """{"stream":"bnbusdt@aggTrade","data":{"e":"aggTrade","s":"BNBUSDT","p":"461.00","q":"1.0","T":$now,"a":5,"m":false}}""",
        )
        manager.ingestStreamMessage(
            """{"stream":"btcusdt@depth20@100ms","data":{"s":"BTCUSDT","bids":[["89999.00","1.0"]],"asks":[["90001.00","1.0"]]}}""",
        )
        assertEquals(90000.00, manager.telemetryFlow.value?.spotPrice!!, 1e-9)
    }

    @Test
    fun `partial ws quote frame stays fail closed and cannot enter live odds`() {
        val client = PredictFunClient(apiKey = "test-key")
        val now = 1_700_000_300_000L
        val frame =
            JSONObject(
                """
                {
                  "marketId": "round-partial",
                  "status": "OPEN",
                  "endsAt": 1700000300,
                  "updateTimestampMs": $now,
                  "outcomes": [
                    {"name": "Up", "indexSet": 1, "bestBid": 0.934, "bestAsk": 0.935}
                  ]
                }
                """.trimIndent(),
            )
        val snapshot = client.snapshotFromPayload(frame, "round-partial", 0.45, now)

        assertEquals(0.935, snapshot?.upBestAsk!!, 1e-9)
        assertNull("A one-sided frame must not invent a Down quote", snapshot.downBestAsk)
        assertEquals(now, snapshot.endsAtMs)

        val state =
            PredictionUiState(
                selectedSymbol = "BNB",
                predictionMarketId = "round-partial",
                predictionMarketSymbol = "BNB",
                predictionMarketRoundEndMs = now,
                predictionMarketHorizon = "5m",
                predictionMarketConnected = true,
                predictionMarketFetchedAtEpochMs = now,
                marketImpliedUpProb = 0.935,
                marketImpliedDownProb = null,
            )
        val partial = state.freshBoundMarketOdds("BNB", "5m", now, now + 1_000L)
        assertNull("Partial quote must not produce LIVE Up", partial.first)
        assertNull("Partial quote must not produce LIVE Down", partial.second)

        val oldExtreme =
            state.copy(
                predictionMarketRoundEndMs = now - 300_000L,
                marketImpliedUpProb = 0.935,
                marketImpliedDownProb = 0.065,
            )
        val previousRound = oldExtreme.freshBoundMarketOdds("BNB", "5m", now, now + 1_000L)
        assertNull("An old round's 93.50/6.50 quote must not re-enter a new round", previousRound.first)
        assertNull(previousRound.second)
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
