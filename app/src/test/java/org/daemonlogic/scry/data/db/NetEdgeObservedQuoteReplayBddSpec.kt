package org.daemonlogic.scry.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.data.repository.AlphaPulseRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NetEdgeObservedQuoteReplayBddSpec {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: AlphaPulseRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository =
            AlphaPulseRepository(
                client = ResilientBinanceClient(),
                database = database,
                cacheDir = null,
                wsManager = BinanceWebSocketManager(),
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun prediction(
        id: String,
        pUp: Double = 0.7,
    ): PredictionEntity =
        PredictionEntity(
            id = id,
            symbol = "BTCUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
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
            pUp = pUp,
        )

    @Test
    fun `given first observed quote then netEdge is recomputed from pUp and ask`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-ne-1", pUp = 0.7))

            val recorded = repository.recordObservedMarketQuote("pending-ne-1", 0.52, 0.48)
            assertTrue(recorded)

            val row = database.predictionDao().getAllPredictions().single()
            assertEquals(0.52, row.marketYesAskPrice!!, 0.0001)
            assertEquals(kotlin.math.abs(0.7 - 0.52) - 0.01, row.netEdge, 1e-9)
        }

    @Test
    fun `given second quote after first then netEdge stays from first quote`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-ne-2", pUp = 0.6))

            assertTrue(repository.recordObservedMarketQuote("pending-ne-2", 0.44, 0.56))
            val firstNetEdge =
                database
                    .predictionDao()
                    .getAllPredictions()
                    .single()
                    .netEdge

            val overwritten = repository.recordObservedMarketQuote("pending-ne-2", 0.99, 0.01)
            assertFalse(overwritten)

            val row = database.predictionDao().getAllPredictions().single()
            assertEquals(firstNetEdge, row.netEdge, 1e-12)
            assertEquals(kotlin.math.abs(0.6 - 0.44) - 0.01, row.netEdge, 1e-9)
        }

    @Test
    fun `given no observed quote then netEdge is not recomputed by quote path`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-ne-3", pUp = 0.65))
            val row = database.predictionDao().getAllPredictions().single()
            // default netEdge 0.0 stays until a quote is recorded
            assertEquals(0.0, row.netEdge, 1e-12)
        }
}
