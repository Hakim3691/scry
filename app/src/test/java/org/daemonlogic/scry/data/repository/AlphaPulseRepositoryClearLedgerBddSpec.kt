package org.daemonlogic.scry.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.db.DecisionRecordEntity
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reset deletes only the price prediction ledger.
 *
 * The decision history is a separate audit log. Clearing it would make the remaining
 * predictions lose their verdict context and would erase history the user did not ask
 * Reset to remove.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlphaPulseRepositoryClearLedgerBddSpec {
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
    fun `given price predictions when ledger is cleared then they are removed`() =
        runBlocking {
            database.predictionDao().insert(prediction())
            assertEquals(1, database.predictionDao().getAllPredictions().size)

            repository.clearLedger()

            assertTrue(
                "Reset must clear the price prediction ledger",
                database.predictionDao().getAllPredictions().isEmpty(),
            )
        }

    @Test
    fun `given decision history when ledger is cleared then it stays`() =
        runBlocking {
            database.decisionRecordDao().insert(decision())
            assertEquals(1, database.decisionRecordDao().getAllDecisionRecords().size)

            repository.clearLedger()

            val remaining = database.decisionRecordDao().getAllDecisionRecords()
            assertEquals("Reset must keep decision history", 1, remaining.size)
            assertEquals("decision-1", remaining.single().id)
        }

    private fun prediction(): PredictionEntity =
        PredictionEntity(
            id = "prediction-1",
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
        )

    private fun decision(): DecisionRecordEntity =
        DecisionRecordEntity(
            id = "decision-1",
            symbol = "BTCUSDT",
            issuedTimestamp = 1_000L,
            state = "NEUTRAL",
            confidence = 0.5,
            source = "Test",
            referenceHorizon = "5m",
            reason = "test verdict",
        )
}
