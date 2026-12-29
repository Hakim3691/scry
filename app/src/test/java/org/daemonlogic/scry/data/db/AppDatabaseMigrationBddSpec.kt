package org.daemonlogic.scry.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room migration coverage for every version step from 3 to 24.
 *
 * Each migration object is checked for its declared version range, and one
 * end-to-end upgrade runs the whole chain (3 -> 24) so a broken step in the
 * middle fails the build instead of a device.
 *
 * Spec Ref: §37 Room Database
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseMigrationBddSpec {
    private val databaseName = "app-database-migration.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(databaseName)
    }

    // ---------------------------------------------------------------- version ranges

    @Test
    fun `migration 3 to 4 maps versions`() {
        assertEquals(3, AppDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, AppDatabase.MIGRATION_3_4.endVersion)
    }

    @Test
    fun `migration 4 to 5 maps versions`() {
        assertEquals(4, AppDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, AppDatabase.MIGRATION_4_5.endVersion)
    }

    @Test
    fun `migration 5 to 6 maps versions`() {
        assertEquals(5, AppDatabase.MIGRATION_5_6.startVersion)
        assertEquals(6, AppDatabase.MIGRATION_5_6.endVersion)
    }

    @Test
    fun `migration 6 to 7 maps versions`() {
        assertEquals(6, AppDatabase.MIGRATION_6_7.startVersion)
        assertEquals(7, AppDatabase.MIGRATION_6_7.endVersion)
    }

    @Test
    fun `migration 7 to 8 maps versions`() {
        assertEquals(7, AppDatabase.MIGRATION_7_8.startVersion)
        assertEquals(8, AppDatabase.MIGRATION_7_8.endVersion)
    }

    @Test
    fun `migration 8 to 9 maps versions`() {
        assertEquals(8, AppDatabase.MIGRATION_8_9.startVersion)
        assertEquals(9, AppDatabase.MIGRATION_8_9.endVersion)
    }

    @Test
    fun `migration 9 to 10 maps versions`() {
        assertEquals(9, AppDatabase.MIGRATION_9_10.startVersion)
        assertEquals(10, AppDatabase.MIGRATION_9_10.endVersion)
    }

    @Test
    fun `migration 10 to 11 maps versions`() {
        assertEquals(10, AppDatabase.MIGRATION_10_11.startVersion)
        assertEquals(11, AppDatabase.MIGRATION_10_11.endVersion)
    }

    @Test
    fun `migration 11 to 12 maps versions`() {
        assertEquals(11, AppDatabase.MIGRATION_11_12.startVersion)
        assertEquals(12, AppDatabase.MIGRATION_11_12.endVersion)
    }

    @Test
    fun `migration 12 to 13 maps versions`() {
        assertEquals(12, AppDatabase.MIGRATION_12_13.startVersion)
        assertEquals(13, AppDatabase.MIGRATION_12_13.endVersion)
    }

    @Test
    fun `migration 13 to 14 maps versions`() {
        assertEquals(13, AppDatabase.MIGRATION_13_14.startVersion)
        assertEquals(14, AppDatabase.MIGRATION_13_14.endVersion)
    }

    @Test
    fun `migration 14 to 15 maps versions`() {
        assertEquals(14, AppDatabase.MIGRATION_14_15.startVersion)
        assertEquals(15, AppDatabase.MIGRATION_14_15.endVersion)
    }

    @Test
    fun `migration 15 to 16 maps versions`() {
        assertEquals(15, AppDatabase.MIGRATION_15_16.startVersion)
        assertEquals(16, AppDatabase.MIGRATION_15_16.endVersion)
    }

    @Test
    fun `migration 16 to 17 maps versions`() {
        assertEquals(16, AppDatabase.MIGRATION_16_17.startVersion)
        assertEquals(17, AppDatabase.MIGRATION_16_17.endVersion)
    }

    @Test
    fun `migration 17 to 18 maps versions`() {
        assertEquals(17, AppDatabase.MIGRATION_17_18.startVersion)
        assertEquals(18, AppDatabase.MIGRATION_17_18.endVersion)
    }

    @Test
    fun `migration 18 to 19 maps versions`() {
        assertEquals(18, AppDatabase.MIGRATION_18_19.startVersion)
        assertEquals(19, AppDatabase.MIGRATION_18_19.endVersion)
    }

    @Test
    fun `migration 19 to 20 maps versions`() {
        assertEquals(19, AppDatabase.MIGRATION_19_20.startVersion)
        assertEquals(20, AppDatabase.MIGRATION_19_20.endVersion)
    }

    @Test
    fun `migration 20 to 21 maps versions`() {
        assertEquals(20, AppDatabase.MIGRATION_20_21.startVersion)
        assertEquals(21, AppDatabase.MIGRATION_20_21.endVersion)
    }

    @Test
    fun `migration 21 to 22 maps versions`() {
        assertEquals(21, AppDatabase.MIGRATION_21_22.startVersion)
        assertEquals(22, AppDatabase.MIGRATION_21_22.endVersion)
    }

    @Test
    fun `migration 22 to 23 maps versions`() {
        assertEquals(22, AppDatabase.MIGRATION_22_23.startVersion)
        assertEquals(23, AppDatabase.MIGRATION_22_23.endVersion)
    }

    @Test
    fun `migration 23 to 24 maps versions`() {
        assertEquals(23, AppDatabase.MIGRATION_23_24.startVersion)
        assertEquals(24, AppDatabase.MIGRATION_23_24.endVersion)
    }

    @Test
    fun `migration 23 to 24 clears legacy synthetic market ask and adds observed down ask`() {
        val database =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        val raw = database.openHelper.writableDatabase
        raw.execSQL("DROP TABLE `predictions`")
        raw.execSQL(
            "CREATE TABLE `predictions` (`id` TEXT NOT NULL, `marketYesAskPrice` REAL, PRIMARY KEY(`id`))",
        )
        raw.execSQL("INSERT INTO `predictions` (`id`, `marketYesAskPrice`) VALUES ('legacy', 0.52)")

        AppDatabase.MIGRATION_23_24.migrate(raw)

        val legacyAsk =
            raw.query("SELECT `marketYesAskPrice` FROM `predictions` WHERE `id` = 'legacy'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                if (cursor.isNull(0)) null else cursor.getDouble(0)
            }
        assertNull("Legacy synthetic 0.52 must not survive as an observed quote", legacyAsk)
        val columns = mutableSetOf<String>()
        raw.query("PRAGMA table_info(`predictions`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) columns += cursor.getString(nameIndex)
        }
        assertTrue(columns.contains("marketDownAskPrice"))
        database.close()
    }

    @Test
    fun `migration chain is contiguous from 3 to 24`() {
        val migrations =
            listOf(
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13,
                AppDatabase.MIGRATION_13_14,
                AppDatabase.MIGRATION_14_15,
                AppDatabase.MIGRATION_15_16,
                AppDatabase.MIGRATION_16_17,
                AppDatabase.MIGRATION_17_18,
                AppDatabase.MIGRATION_18_19,
                AppDatabase.MIGRATION_19_20,
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22,
                AppDatabase.MIGRATION_22_23,
                AppDatabase.MIGRATION_23_24,
            )
        assertEquals(3, migrations.first().startVersion)
        assertEquals(24, migrations.last().endVersion)
        for (i in 1 until migrations.size) {
            assertEquals(
                "Migration chain must be contiguous",
                migrations[i - 1].endVersion,
                migrations[i].startVersion,
            )
        }
    }

    // ---------------------------------------------------------------- end-to-end upgrade

    @Test
    fun `given a version 3 database when opened at the current version then every migration runs and the schema validates`() =
        runBlocking {
            writeVersion3Database()

            val upgraded = openAtCurrentVersion()
            val raw = upgraded.openHelper.writableDatabase

            assertEquals("Room must record the upgraded version", 24, queryInt(raw, "PRAGMA user_version"))
            upgraded.close()
        }

    // ---------------------------------------------------------------- helpers

    private val v10CoinColumns =
        listOf(
            "symbol",
            "lastPrice",
            "highPrice",
            "lowPrice",
            "openPrice",
            "volume",
            "realTakerBuyRatio",
            "displacement",
            "exactOI",
            "volToOiRatio",
            "priceChangePercent",
            "calmarRatio",
            "sharpeRatio",
            "annualizedVol",
            "maxDrawdown",
            "daysPassedAll",
            "passedTodayAll",
            "passed10DRule",
            "filter1Passed",
            "filter1Val",
            "filter2Passed",
            "filter2Val",
            "filter3Passed",
            "filter3Val",
            "filter4Passed",
            "filter4Val",
            "rank",
        )

    private val v10CoinDdl =
        "CREATE TABLE IF NOT EXISTS `screened_coins` (" +
            "`symbol` TEXT NOT NULL, `lastPrice` REAL NOT NULL, `highPrice` REAL NOT NULL, " +
            "`lowPrice` REAL NOT NULL, `openPrice` REAL NOT NULL, `volume` REAL NOT NULL, " +
            "`realTakerBuyRatio` REAL NOT NULL, `displacement` REAL NOT NULL, " +
            "`exactOI` REAL NOT NULL, `volToOiRatio` REAL NOT NULL, " +
            "`priceChangePercent` REAL NOT NULL, `calmarRatio` REAL NOT NULL, " +
            "`sharpeRatio` REAL NOT NULL, `annualizedVol` REAL NOT NULL, " +
            "`maxDrawdown` REAL NOT NULL, `daysPassedAll` INTEGER NOT NULL, " +
            "`passedTodayAll` INTEGER NOT NULL, `passed10DRule` INTEGER NOT NULL, " +
            "`filter1Passed` INTEGER NOT NULL, `filter1Val` TEXT NOT NULL, " +
            "`filter2Passed` INTEGER NOT NULL, `filter2Val` TEXT NOT NULL, " +
            "`filter3Passed` INTEGER NOT NULL, `filter3Val` TEXT NOT NULL, " +
            "`filter4Passed` INTEGER NOT NULL, `filter4Val` TEXT NOT NULL, " +
            "`rank` INTEGER NOT NULL, PRIMARY KEY(`symbol`))"

    private fun writeVersion3Database() {
        val current =
            Room
                .databaseBuilder(context, AppDatabase::class.java, databaseName)
                .allowMainThreadQueries()
                .build()
        val raw = current.openHelper.writableDatabase

        // Drop every table introduced after version 3.
        for (table in listOf(
            "decision_records",
            "ensemble_weights",
            "proactive_audit_ledger",
            "pattern_ledger",
            "pattern_sgd_weights",
            "trade_ideas",
            "screened_universe_state",
            "strategy_signal_ledger",
            "crypto_assets",
            "campaign_records",
            "audit_trail",
            "htf_candles",
            "active_coins",
            "coin_universe_meta",
        )) {
            raw.execSQL("DROP TABLE IF EXISTS `$table`")
        }

        // Recreate predictions at its version-3 shape (no W4/W5/W6 drift terms,
        // no prediction-market telemetry columns).
        raw.execSQL("DROP TABLE IF EXISTS `predictions`")
        raw.execSQL(
            "CREATE TABLE IF NOT EXISTS `predictions` (" +
                "`id` TEXT NOT NULL, `symbol` TEXT NOT NULL, `horizonId` TEXT NOT NULL, " +
                "`horizonLabel` TEXT NOT NULL, `modelType` TEXT NOT NULL, `minutes` INTEGER NOT NULL, " +
                "`issuedTimestamp` INTEGER NOT NULL, `targetTimestamp` INTEGER NOT NULL, " +
                "`basePrice` REAL NOT NULL, `predictedPrice` REAL NOT NULL, " +
                "`upperBound` REAL NOT NULL, `lowerBound` REAL NOT NULL, " +
                "`muK` REAL NOT NULL, `muP` REAL NOT NULL, `muAlpha` REAL NOT NULL, " +
                "`settled` INTEGER NOT NULL, `realizedPrice` REAL, `errorDollar` REAL, " +
                "`errorPct` REAL, `inCone` INTEGER, `learningAction` TEXT NOT NULL, " +
                "`modelProvider` TEXT NOT NULL, `versionTag` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`))",
        )

        // Recreate screened_coins at its version-3 shape (no first-admission column).
        raw.execSQL("DROP TABLE IF EXISTS `screened_coins`")
        raw.execSQL(v10CoinDdl)

        raw.execSQL("PRAGMA user_version = 3")
        assertEquals(3, queryInt(raw, "PRAGMA user_version"))
        current.close()
    }

    private fun openAtCurrentVersion(): AppDatabase =
        Room
            .databaseBuilder(context, AppDatabase::class.java, databaseName)
            .allowMainThreadQueries()
            .addMigrations(
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13,
                AppDatabase.MIGRATION_13_14,
                AppDatabase.MIGRATION_14_15,
                AppDatabase.MIGRATION_15_16,
                AppDatabase.MIGRATION_16_17,
                AppDatabase.MIGRATION_17_18,
                AppDatabase.MIGRATION_18_19,
                AppDatabase.MIGRATION_19_20,
                AppDatabase.MIGRATION_20_21,
                AppDatabase.MIGRATION_21_22,
                AppDatabase.MIGRATION_22_23,
                AppDatabase.MIGRATION_23_24,
            ).build()

    private fun queryInt(
        raw: androidx.sqlite.db.SupportSQLiteDatabase,
        sql: String,
    ): Int = raw.query(sql).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else -1 }
}
