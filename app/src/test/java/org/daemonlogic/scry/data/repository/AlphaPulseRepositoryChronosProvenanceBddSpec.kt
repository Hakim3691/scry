package org.daemonlogic.scry.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.db.DecisionRecordEntity
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.adaptive.ModelHealthTelemetry
import org.daemonlogic.scry.domain.adaptive.SourceType
import org.daemonlogic.scry.domain.ml.TsfmInput
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecast
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecaster
import org.daemonlogic.scry.domain.quant.ModelState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlphaPulseRepositoryChronosProvenanceBddSpec {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        ModelHealthTelemetry.reset()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private class FakeClient : ResilientBinanceClient() {
        override suspend fun getJsonObject(path: String): JSONObject {
            require(path.startsWith("/api/v3/ticker/24hr")) { "Unexpected object path: $path" }
            return JSONObject(
                """{"lastPrice":"60000.0","priceChangePercent":"0.85","highPrice":"60500.0","lowPrice":"59200.0"}""",
            )
        }

        override suspend fun getJsonArray(path: String): JSONArray {
            val limit = path.substringAfter("limit=").toIntOrNull() ?: 120
            val array = JSONArray()
            var close = 59_000.0
            repeat(limit) { index ->
                val open = close
                close = open * 1.0005
                val openTime = 1_700_000_000_000L + index * 60_000L
                array.put(
                    JSONArray().apply {
                        put(openTime)
                        put(open)
                        put(close * 1.0005)
                        put(open * 0.9995)
                        put(close)
                        put(120.0)
                        put(openTime + 59_999L)
                        put(7_200_000.0)
                        put(300)
                        put(60.0)
                        put(3_600_000.0)
                        put(0.0)
                    },
                )
            }
            return array
        }

        override suspend fun fetchDepth(
            symbol: String,
            limit: Int,
        ): org.daemonlogic.scry.domain.quant.DepthSnapshot =
            org.daemonlogic.scry.domain.quant.DepthSnapshot(
                bids =
                    (0 until 10).map {
                        org.daemonlogic.scry.domain.quant
                            .DepthTier(price = 60_000.0 - it * 5.0, quantity = 2.0)
                    },
                asks =
                    (0 until 10).map {
                        org.daemonlogic.scry.domain.quant
                            .DepthTier(price = 60_005.0 + it * 5.0, quantity = 2.0)
                    },
            )

        override suspend fun fetchAggTrades(
            symbol: String,
            limit: Int,
        ): List<Double> = emptyList()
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

    @Test
    fun `missing chronos does not masquerade as zero disagreement`() =
        runBlocking {
            val client = FakeClient()
            val wsManager =
                object : org.daemonlogic.scry.data.network.BinanceWebSocketManager() {
                    override fun startStreaming(symbol: String) = Unit

                    override val telemetryFlow: MutableStateFlow<org.daemonlogic.scry.data.network.LiveStreamTelemetry?> =
                        MutableStateFlow(null)
                }
            val repository =
                AlphaPulseRepository(
                    client = client,
                    database = db,
                    wsManager = wsManager,
                    tsfmForecaster = NoTsfmForecaster(),
                    clock = { 1_700_000_100_000L },
                )

            repository.executeAssetEvaluation(symbol = "BTCUSDT", modelState = ModelState())

            val record: DecisionRecordEntity? = db.decisionRecordDao().latest("BTCUSDT")
            assertTrue(record != null)
            // No Needle 3 checkpoint mounted in tests, so the source must be deterministic.
            assertEquals("DETERMINISTIC", record!!.source)
            assertTrue(record.reason.isNotBlank())

            val predictions = db.predictionDao().getAllPredictions()
            assertTrue(predictions.isNotEmpty())
            predictions.forEach { p ->
                assertEquals(0.0, p.muW4, 0.0001)
                assertEquals("", p.modelProvider)
                assertNull(p.marketYesAskPrice)
                assertNull(p.marketDownAskPrice)
            }

            assertEquals(SourceType.NOT_LOADED, ModelHealthTelemetry.entry("w4_price")?.sourceType)
        }
}
