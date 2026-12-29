package org.daemonlogic.scry.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Prediction rows store only real Predict.fun quotes, never the telemetry baseline.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlphaPulseRepositoryObservedQuoteBddSpec {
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

    @Test
    fun `given pending row when first observed quote is recorded then actual up and down are stored`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-1"))

            val recorded = repository.recordObservedMarketQuote("pending-1", 0.52, 0.48)

            assertTrue(recorded)
            val row = database.predictionDao().getAllPredictions().single()
            assertEquals(0.52, row.marketYesAskPrice!!, 0.0001)
            assertEquals(0.48, row.marketDownAskPrice!!, 0.0001)
            val snapshot = row.toSettlementSnapshot()
            assertEquals(0.52, snapshot.marketImpliedUpProb!!, 0.0001)
            assertEquals(0.48, snapshot.marketImpliedDownProb!!, 0.0001)
        }

    @Test
    fun `given row already has observed quote when another quote arrives then first quote is kept`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-2"))
            assertTrue(repository.recordObservedMarketQuote("pending-2", 0.44, 0.56))

            val overwritten = repository.recordObservedMarketQuote("pending-2", 0.61, 0.39)

            assertFalse(overwritten)
            val row = database.predictionDao().getAllPredictions().single()
            assertEquals(0.44, row.marketYesAskPrice!!, 0.0001)
            assertEquals(0.56, row.marketDownAskPrice!!, 0.0001)
        }

    @Test
    fun `given no observed quote when snapshot is built then market odds stay null`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "settled-1", settled = true))

            val row = database.predictionDao().getAllPredictions().single()
            val snapshot = row.toSettlementSnapshot()

            assertNull(snapshot.marketUpOdds)
            assertNull(snapshot.marketDownOdds)
            assertNull(snapshot.marketImpliedUpProb)
            assertNull(snapshot.marketImpliedDownProb)
            assertNull(snapshot.marketYesAskPrice)
        }

    @Test
    fun `given invalid or settled target when quote is recorded then row stays unbound`() =
        runBlocking {
            database.predictionDao().insert(prediction(id = "pending-3"))
            database.predictionDao().insert(prediction(id = "settled-2", settled = true))

            assertFalse(repository.recordObservedMarketQuote("pending-3", 1.2, -0.1))
            assertFalse(repository.recordObservedMarketQuote("pending-3", Double.NaN, null))
            assertFalse(repository.recordObservedMarketQuote("settled-2", 0.52, 0.48))

            val rows = database.predictionDao().getAllPredictions().associateBy { it.id }
            listOf("pending-3", "settled-2").forEach { id ->
                val row = rows.getValue(id)
                assertNull(row.marketYesAskPrice)
                assertNull(row.marketDownAskPrice)
            }
        }

    private fun prediction(
        id: String,
        settled: Boolean = false,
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
            settled = settled,
        )
}
