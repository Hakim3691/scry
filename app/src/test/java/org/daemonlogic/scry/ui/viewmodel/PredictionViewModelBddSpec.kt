package org.daemonlogic.scry.ui.viewmodel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.SeriesLookupResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
