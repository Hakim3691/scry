package org.daemonlogic.scry.ui.viewmodel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.PredictionMarketSnapshot
import org.daemonlogic.scry.data.network.RoundMatch
import org.daemonlogic.scry.data.network.SeriesLookupResult
import org.daemonlogic.scry.domain.resolveDisplayNetEdge
import org.daemonlogic.scry.ui.model.normalizeUiHorizonFilter
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictionViewModelBddSpec {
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
    fun `select coin updates state`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        assertEquals("BTCUSDT", vm.uiState.value.selectedSymbol)
        vm.setHorizonFilter("1h")
        assertEquals("1h", vm.uiState.value.horizonFilter)
    }

    @Test
    fun `coin switch clears decision strip state`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.updateDecisionStripState("BTCUSDT", "15m", DecisionStripState(upPct = 42.0, downPct = 58.0, stakeUsd = 5.0, feeRate = 0.01))
        assertEquals(42.0, vm.decisionStripState("BTCUSDT", "15m").upPct, 1e-9)

        vm.selectCoin("ETHUSDT")
        assertEquals(DecisionStripState(), vm.decisionStripState("BTCUSDT", "15m"))
        assertEquals(DecisionStripState(), vm.decisionStripState("ETHUSDT", "15m"))
        assertEquals("ETHUSDT", vm.uiState.value.selectedSymbol)
    }

    @Test
    fun `decision strip state is keyed by symbol and horizon`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.updateDecisionStripState("BTCUSDT", "15m", DecisionStripState(upPct = 1.0))
        vm.updateDecisionStripState("BTCUSDT", "1h", DecisionStripState(upPct = 2.0))
        assertEquals(1.0, vm.decisionStripState("BTCUSDT", "15m").upPct, 1e-9)
        assertEquals(2.0, vm.decisionStripState("BTCUSDT", "1h").upPct, 1e-9)
        assertEquals(0.0, vm.decisionStripState("BTCUSDT", "5m").upPct, 1e-9)
    }

    @Test
    fun `blank key surfaces missing api key`() =
        runTest {
            val vm = PredictionViewModel(PredictFunClient(apiKey = ""))
            vm.bindPredictionRound("BNB", "5m", 1700000300000L, 0.5)
            assertEquals("MISSING_API_KEY", vm.uiState.value.predictionMarketStatus)
        }

    @Test
    fun `invalid params surface invalid params`() =
        runTest {
            val vm = PredictionViewModel(PredictFunClient(apiKey = "test-key"))
            vm.bindPredictionRound("", "5m", 0L, 0.5)
            assertEquals("INVALID_PARAMS", vm.uiState.value.predictionMarketStatus)
        }

    @Test
    fun `view model maps auth and fetch statuses from typed results`() {
        val viewModelSource = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt").readText()
        assertTrue(viewModelSource.contains("SeriesLookupResult.AuthError -> \"AUTH_ERROR\""))
        assertTrue(viewModelSource.contains("SeriesLookupResult.FetchError -> \"FETCH_ERROR\""))
        assertTrue(viewModelSource.contains("SeriesLookupResult.MissingApiKey -> \"MISSING_API_KEY\""))
    }

    @Test
    fun `unbound markets render dash dash for odds`() {
        val strip = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(strip.contains("marketYesAskPrice: Double? = null"))
        assertFalse(strip.contains("marketYesAskPrice: Double = 0.52"))
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertFalse(screen.contains("?: 0.52"))
    }

    @Test
    fun `base price stays separate from venue start price`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("stripRow.basePrice"))
        val client = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(client.contains("venueStartPrice"))
    }

    @Test
    fun `fetch error leaves market odds unbound and keeps fetch error status`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            val vm = PredictionViewModel(client)
            vm.bindPredictionRound("BNB", "5m", 1700000300000L, 0.5)
            val deadline = System.currentTimeMillis() + 5000L
            while (vm.uiState.value.predictionMarketStatus == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(50L)
                advanceUntilIdle()
            }
            val state = vm.uiState.value
            assertEquals("FETCH_ERROR", state.predictionMarketStatus)
            assertNull("FETCH_ERROR must not inject synthetic Up odds", state.marketImpliedUpProb)
            assertNull("FETCH_ERROR must not inject synthetic Down odds", state.marketImpliedDownProb)
            assertFalse(state.predictionMarketConnected)
            server.shutdown()
            Dispatchers.resetMain()
        }

    @Test
    fun `failing round does not reuse stale series result`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val server = MockWebServer()
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"data":[{"slug":"bnb-updown-5m","symbol":"BNB","intervalSeconds":300,"active":true}]}"""),
            )
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"UNAUTHORIZED"}"""))
            val client = PredictFunClient(apiKey = "test-key", restBase = base)
            client.setLastSeriesLookupResultForTest(SeriesLookupResult.Matched("stale", 300))
            client.setLastRoundLookupResultForTest(null)
            val vm = PredictionViewModel(client)
            vm.bindPredictionRound("BNB", "5m", 1700000300000L, 0.5)
            val deadline = System.currentTimeMillis() + 5000L
            while (vm.uiState.value.predictionMarketStatus == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(50L)
                advanceUntilIdle()
            }
            assertEquals("AUTH_ERROR", vm.uiState.value.predictionMarketStatus)
            assertTrue(client.lastRoundLookupResultForTest() is SeriesLookupResult.AuthError)
            server.shutdown()
            Dispatchers.resetMain()
        }

    private class FakePredictFunClient(
        private val snapshots: MutableStateFlow<PredictionMarketSnapshot?>,
    ) : PredictFunClient(apiKey = "test-key") {
        var connectedMarketId: String? = null

        override val snapshot: StateFlow<PredictionMarketSnapshot?> = snapshots

        override suspend fun resolveRoundResult(
            symbol: String,
            horizon: String,
            roundEndMs: Long,
        ): SeriesLookupResult =
            SeriesLookupResult.Resolved(
                slug = "bnb-updown-5m",
                intervalSeconds = 300,
                round =
                    RoundMatch(
                        marketId = "round-bnb-5m",
                        slug = "bnb-updown-5m",
                        endsAtMs = roundEndMs,
                        symbol = symbol,
                    ),
            )

        override fun connect(
            marketId: String,
            spotUpProb: Double,
        ) {
            connectedMarketId = marketId
        }

        override fun disconnect() = Unit
    }

    @Test
    fun `round end mismatch clears live odds net edge and marks quote stale`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val snapshots = MutableStateFlow<PredictionMarketSnapshot?>(null)
                val client = FakePredictFunClient(snapshots)
                val vm = PredictionViewModel(client)
                val roundEndMs = 1_700_000_600_000L
                val now = System.currentTimeMillis()
                vm.setProbabilityTelemetry(pUp = 0.45, pDown = 0.55, netEdge = 0.12, gateReason = "TRADE")
                vm.bindPredictionRound("BNB", "5m", roundEndMs, 0.45)
                advanceUntilIdle()
                assertEquals("round-bnb-5m", client.connectedMarketId)

                val livePayload =
                    JSONObject(
                        """
                        {
                          "marketId": "round-bnb-5m",
                          "status": "OPEN",
                          "endsAt": 1700000600,
                          "updateTimestampMs": $now,
                          "outcomes": [
                            {"name": "Up", "indexSet": 1, "bestBid": 0.934, "bestAsk": 0.935},
                            {"name": "Down", "indexSet": 2, "bestBid": 0.064, "bestAsk": 0.065}
                          ]
                        }
                        """.trimIndent(),
                    )
                val live = client.snapshotFromPayload(livePayload, "round-bnb-5m", 0.45, now)!!
                assertEquals("Seconds endsAt normalizes to millis", roundEndMs, live.endsAtMs)
                snapshots.value = live
                advanceUntilIdle()
                val liveState = vm.uiState.value
                assertTrue(liveState.predictionMarketConnected)
                assertEquals(0.935, liveState.marketImpliedUpProb!!, 1e-9)
                assertEquals(0.065, liveState.marketImpliedDownProb!!, 1e-9)
                assertNotNull(
                    "A bound two-sided quote must produce a Net Edge",
                    resolveDisplayNetEdge(liveState.pUp, liveState.marketImpliedUpProb, liveState.marketImpliedDownProb),
                )

                val mismatchPayload =
                    JSONObject(
                        """
                        {
                          "marketId": "round-bnb-5m",
                          "status": "OPEN",
                          "endsAt": 1700000300,
                          "updateTimestampMs": $now,
                          "outcomes": [
                            {"name": "Up", "indexSet": 1, "bestBid": 0.934, "bestAsk": 0.935},
                            {"name": "Down", "indexSet": 2, "bestBid": 0.064, "bestAsk": 0.065}
                          ]
                        }
                        """.trimIndent(),
                    )
                val mismatch = client.snapshotFromPayload(mismatchPayload, "round-bnb-5m", 0.45, now)!!
                assertEquals(
                    "Seconds endsAt on a mismatched round still normalizes to millis",
                    1_700_000_300_000L,
                    mismatch.endsAtMs,
                )
                ShadowLog.clear()
                snapshots.value = mismatch
                advanceUntilIdle()

                val stale = vm.uiState.value
                assertEquals("Stale", stale.predictionMarketStatus)
                assertTrue(stale.marketStale)
                assertTrue(stale.isMarketStale)
                assertFalse(stale.predictionMarketConnected)
                assertNull("Mismatched round must clear live Up odds", stale.marketImpliedUpProb)
                assertNull("Mismatched round must clear live Down odds", stale.marketImpliedDownProb)
                assertNull(stale.predictionMarketFetchedAtEpochMs)
                val odds = stale.freshBoundMarketOdds("BNB", "5m", roundEndMs, now + 1_000L)
                assertNull("Market must show dash for Up", odds.first)
                assertNull("Market must show dash for Down", odds.second)
                assertNull(
                    "Net Edge must clear when the round quote is unbound",
                    resolveDisplayNetEdge(stale.pUp, stale.marketImpliedUpProb, stale.marketImpliedDownProb),
                )
                val logs = ShadowLog.getLogsForTag("PredictionViewModel")
                assertTrue(
                    "The stale transition must log reason=round_mismatch",
                    logs.any { it.msg.contains("reason=round_mismatch") },
                )
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `live venue quote shape populates up and down odds and logs exact unavailable reason`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val snapshots = MutableStateFlow<PredictionMarketSnapshot?>(null)
                val client = FakePredictFunClient(snapshots)
                val vm = PredictionViewModel(client)
                val roundEndMs = 1_700_000_600_000L
                val now = System.currentTimeMillis()
                vm.setProbabilityTelemetry(pUp = 0.45, pDown = 0.55, netEdge = 0.12, gateReason = "TRADE")
                vm.bindPredictionRound("BNB", "5m", roundEndMs, 0.45)
                advanceUntilIdle()

                val live =
                    PredictFunClient(apiKey = "test-key").snapshotFromPayload(
                        JSONObject(
                            """{"marketId":"round-bnb-5m","updateTimestampMs":$now,"bestBid":{"price":0.40,"size":2000},"bestAsk":{"price":0.41,"size":1500}}""",
                        ),
                        "round-bnb-5m",
                        0.45,
                        now,
                    )!!
                snapshots.value = live
                advanceUntilIdle()
                val liveState = vm.uiState.value
                assertTrue(liveState.predictionMarketConnected)
                assertEquals(0.41, liveState.marketImpliedUpProb!!, 1e-9)
                assertEquals(0.60, liveState.marketImpliedDownProb!!, 1e-9)

                ShadowLog.clear()
                val partial =
                    PredictFunClient(apiKey = "test-key").snapshotFromPayload(
                        JSONObject(
                            """{"marketId":"round-bnb-5m","updateTimestampMs":$now,"bestAsk":{"price":0.41,"size":1500}}""",
                        ),
                        "round-bnb-5m",
                        0.45,
                        now,
                    )!!
                snapshots.value = partial
                advanceUntilIdle()
                val partialState = vm.uiState.value
                assertEquals("PARTIAL_QUOTE", partialState.predictionMarketStatus)
                assertNull(partialState.marketImpliedUpProb)
                assertNull(partialState.marketImpliedDownProb)
                assertTrue(
                    "A missing Down ask must log the exact side",
                    ShadowLog.getLogsForTag("PredictionViewModel").any {
                        it.msg.contains("reason=partial_quote missing_no_ask")
                    },
                )

                ShadowLog.clear()
                val staleTs = now - PREDICT_MARKET_QUOTE_TTL_MS - 1L
                val stale =
                    PredictFunClient(apiKey = "test-key").snapshotFromPayload(
                        JSONObject(
                            """{"marketId":"round-bnb-5m","updateTimestampMs":$staleTs,"bestBid":[0.40,2000],"bestAsk":[0.41,1500]}""",
                        ),
                        "round-bnb-5m",
                        0.45,
                        staleTs,
                    )!!
                snapshots.value = stale
                advanceUntilIdle()
                assertEquals("Stale", vm.uiState.value.predictionMarketStatus)
                assertTrue(
                    "A stale quote must log ageMs and ttlMs",
                    ShadowLog.getLogsForTag("PredictionViewModel").any {
                        it.msg.contains("reason=stale_quote ageMs=") && it.msg.contains("ttlMs=$PREDICT_MARKET_QUOTE_TTL_MS")
                    },
                )
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `coin switch clears the old filter rows and counters`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.setHorizonFilter("1h")
        vm.setPredictions(listOf(prediction("btc-1h", "BTCUSDT", "1h")))
        assertEquals("1h", vm.uiState.value.horizonFilter)
        assertEquals(1, vm.uiState.value.pendingCount)

        vm.selectCoin("BNBUSDT")

        val switched = vm.uiState.value
        assertEquals("BNBUSDT", switched.selectedSymbol)
        assertEquals("ALL", switched.horizonFilter)
        assertTrue(switched.predictions.isEmpty())
        assertEquals(0, switched.pendingCount)
        assertEquals(0, switched.settledCount)

        vm.setPredictions(listOf(prediction("bnb-5m", "BNBUSDT", "5m")))
        assertEquals(1, vm.uiState.value.pendingCount)
        assertEquals(0, vm.uiState.value.settledCount)
    }

    @Test
    fun `hidden 1m and 30m filters fall back to ALL and stay out of visible counts`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.setHorizonFilter("1m")
        assertEquals("ALL", vm.uiState.value.horizonFilter)
        vm.setHorizonFilter("30m")
        assertEquals("ALL", vm.uiState.value.horizonFilter)
        vm.setPredictions(
            listOf(
                prediction("btc-1m", "BTCUSDT", "1m"),
                prediction("btc-30m", "BTCUSDT", "30m"),
                prediction("btc-5m", "BTCUSDT", "5m"),
                prediction("btc-5m-settled", "BTCUSDT", "5m").copy(
                    settled = true,
                    inCone = true,
                    realizedPrice = 101.0,
                    venuePriceToBeat = 100.0,
                ),
            ),
        )

        val state = vm.uiState.value
        assertEquals("All stored rows remain available in state", 4, state.predictions.size)
        assertEquals("1m and 30m rows stay out of pending counts", 1, state.pendingCount)
        assertEquals("1m and 30m rows stay out of settled counts", 1, state.settledCount)
        assertEquals(1, state.upDownTotal)
    }

    @Test
    fun `clear ledger resets filter settled toggle and counters for a fresh reload`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.setHorizonFilter("1h")
        vm.setShowSettled(true)
        vm.setPredictions(listOf(prediction("btc-1h", "BTCUSDT", "1h")))
        assertEquals(1, vm.uiState.value.pendingCount)

        vm.clearLedger()

        val cleared = vm.uiState.value
        assertEquals("ALL", cleared.horizonFilter)
        assertFalse(cleared.showSettled)
        assertTrue(cleared.predictions.isEmpty())
        assertEquals(0, cleared.pendingCount)
        assertEquals(0, cleared.settledCount)
        assertEquals(0, cleared.upDownTotal)

        vm.setPredictions(listOf(prediction("btc-new", "BTCUSDT", "5m")))
        assertEquals(1, vm.uiState.value.pendingCount)
    }

    @Test
    fun `fresh bound market odds expire after 30 seconds and horizon filters normalize hidden values`() {
        val now = 1_700_000_000_000L
        val state =
            PredictionUiState(
                predictionMarketConnected = true,
                predictionMarketId = "round-1",
                predictionMarketSymbol = "BNB",
                predictionMarketHorizon = "5m",
                predictionMarketRoundEndMs = 1_700_000_300_000L,
                predictionMarketFetchedAtEpochMs = now,
                marketImpliedUpProb = 0.61,
                marketImpliedDownProb = 0.39,
            )
        assertEquals(
            0.61 to 0.39,
            state.freshBoundMarketOdds("BNB", "5m", 1_700_000_300_000L, now + PREDICT_MARKET_QUOTE_TTL_MS - 1L),
        )
        assertEquals(
            null to null,
            state.freshBoundMarketOdds("BNB", "5m", 1_700_000_300_000L, now + PREDICT_MARKET_QUOTE_TTL_MS),
        )
        assertEquals("ALL", normalizeUiHorizonFilter("1m"))
        assertEquals("ALL", normalizeUiHorizonFilter("30m"))
        assertEquals("5m", normalizeUiHorizonFilter("5m"))
    }

    private fun prediction(
        id: String,
        symbol: String,
        horizon: String,
    ): PredictionEntity =
        PredictionEntity(
            id = id,
            symbol = symbol,
            horizonId = horizon,
            horizonLabel = horizon,
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = 301_000L,
            basePrice = 100.0,
            predictedPrice = 101.0,
            upperBound = 102.0,
            lowerBound = 99.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = false,
        )
}
