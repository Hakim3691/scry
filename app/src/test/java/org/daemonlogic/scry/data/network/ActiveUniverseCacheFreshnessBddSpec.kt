package org.daemonlogic.scry.data.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.repository.AlphaPulseRepository
import org.daemonlogic.scry.domain.ml.TsfmInput
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecast
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecaster
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Warm active-universe cache must hit inside TTL and keep stale rows when a refresh fails. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActiveUniverseCacheFreshnessBddSpec {
    private lateinit var db: AppDatabase
    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `warm universe uses TTL cache and keeps stale tickers when refresh fails`() =
        runBlocking {
            val client = UniverseClient()
            val repository =
                AlphaPulseRepository(
                    client = client,
                    database = db,
                    wsManager = SilentStreamManager(),
                    tsfmForecaster = NoTsfmForecaster(),
                    clock = { now },
                )

            val first = repository.loadActiveUniverse()
            assertEquals(listOf("BTCUSDT"), first.map { it.symbol })
            assertEquals(2, client.calls.size)

            val warm = repository.loadActiveUniverse()
            assertEquals(listOf("BTCUSDT"), warm.map { it.symbol })
            assertEquals("Warm reload inside TTL must not hit the network", 2, client.calls.size)

            now += 61_000L
            client.failTicker = true
            val afterFailedRefresh = repository.loadActiveUniverse()
            assertEquals(
                "A failed ticker refresh must keep the last cached rows",
                listOf("BTCUSDT"),
                afterFailedRefresh.map { it.symbol },
            )
            assertEquals("Only the stale ticker retries; exchangeInfo stays cached", 3, client.calls.size)
            assertTrue(client.calls.last() == "/api/v3/ticker/24hr")
        }

    private class UniverseClient : ResilientBinanceClient() {
        val calls: MutableList<String> = mutableListOf()
        var failTicker: Boolean = false

        override suspend fun getJsonArray(path: String): JSONArray {
            calls += path
            if (path == "/api/v3/ticker/24hr") {
                if (failTicker) throw IOException("offline")
                return JSONArray(
                    """
                    [{"symbol":"BTCUSDT","lastPrice":"60000.0","highPrice":"61000.0",
                      "lowPrice":"59000.0","openPrice":"59500.0",
                      "quoteVolume":"1000000.0","priceChangePercent":"0.8"}]
                    """.trimIndent(),
                )
            }
            throw IOException("unexpected array path $path")
        }

        override suspend fun getJsonObject(path: String): JSONObject {
            calls += path
            if (path == "/api/v3/exchangeInfo") {
                return JSONObject("""{"symbols":[{"symbol":"BTCUSDT","status":"TRADING"}]}""")
            }
            throw IOException("unexpected object path $path")
        }
    }

    private class SilentStreamManager : BinanceWebSocketManager() {
        override fun startStreaming(symbol: String) = Unit
    }

    private class NoTsfmForecaster : TsfmForecaster {
        override suspend fun syncMountedModels(modelIds: List<String>) = Unit

        override suspend fun forecast(
            modelId: String,
            tfmInput: TsfmInput,
            closes: DoubleArray,
            steps: Int,
        ): TsfmForecast? = null
    }
}
