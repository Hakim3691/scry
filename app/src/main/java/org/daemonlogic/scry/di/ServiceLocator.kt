package org.daemonlogic.scry.di

import android.content.Context
import org.daemonlogic.scry.ScryApplication
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.BybitProvider
import org.daemonlogic.scry.data.network.FailoverExchangeProvider
import org.daemonlogic.scry.data.network.HyperliquidProvider
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.data.repository.AlphaPulseRepository
import java.io.File

/**
 * Minimal manual dependency container (Phase 0 composition seam).
 *
 * Every long-lived subsystem (network client, Room database, WebSocket
 * manager, repository) is created lazily and shared process-wide from this
 * single seam instead of being constructed ad-hoc inside ViewModel/Service.
 *
 * Test seam: unit/integration tests call [overrideForTesting] first, before
 * any production component is resolved, to substitute fakes/in-memory
 * implementations (e.g. Robolectric + in-memory Room). Production code always
 * resolves through [repository]/[database].
 *
 * Spec Ref: §61 Recommended Final Architecture
 */
object ServiceLocator {
    @Volatile
    private var overridden: Graph? = null

    @Volatile
    private var production: Graph? = null

    @Volatile
    private var appContext: Context? = null

/** Immutable wiring of the app's long-lived dependencies. */
    class Graph(
        val client: ResilientBinanceClient,
        val database: AppDatabase,
        val wsManager: BinanceWebSocketManager,
        val repository: AlphaPulseRepository,
        val cacheDir: File?,
        val failoverProvider: FailoverExchangeProvider,
    )

    /**
     * Resolve the process-wide [Graph], building the production graph from
     * [context] on first access.
     */
    fun graph(context: Context): Graph {
        appContext = context.applicationContext
        overridden?.let { return it }
        return production ?: synchronized(this) {
            production ?: buildProduction(context.applicationContext).also { production = it }
        }
    }

    /**
     * Install a test graph. Must be called before any UI/service component
     * resolves the locator. Test teardown should call [reset] to restore the
     * production graph for subsequent tests in the same JVM.
     */
    fun overrideForTesting(graph: Graph) {
        synchronized(this) { overridden = graph }
    }

    /** Drop the test override so production wiring is used again. */
    fun reset() {
        synchronized(this) { overridden = null }
    }

    /** Explicitly drop the built production graph (used by test teardown). */
    fun clearProduction() {
        synchronized(this) { production = null }
    }

    fun database(context: Context): AppDatabase = graph(context).database

    fun repository(context: Context): AlphaPulseRepository = graph(context).repository

    fun failoverProvider(context: Context): FailoverExchangeProvider = graph(context).failoverProvider

    /** Predict.fun is separate from the Room candle cache and the Chronos-3 model. */
    val predictFun: PredictFunClient by lazy {
        val ctx = appContext ?: ScryApplication.appContext
        val dao = ctx?.let { AppDatabase.getDatabase(it).seriesCatalogDao() }
        PredictFunClient(seriesCatalogDao = dao)
    }

    private fun buildProduction(appContext: Context): Graph {
        val database = AppDatabase.getDatabase(appContext)
        // Share one client and the Room candle cache so chart, calibration and the
        // evaluation cycle reuse the same TTL/delta kline store.
        val client = ResilientBinanceClient(candleDao = database.candleDao())
        val wsManager = BinanceWebSocketManager()
        val repository =
            AlphaPulseRepository(
                client = client,
                database = database,
                cacheDir = appContext.cacheDir,
                wsManager = wsManager,
            )
        val failoverProvider =
            FailoverExchangeProvider(
                binanceProvider =
                    org.daemonlogic.scry.data.network
                        .BinanceProvider(client, wsManager),
                bybitProvider = BybitProvider(),
                hyperliquidProvider = HyperliquidProvider(),
            )
        return Graph(client, database, wsManager, repository, appContext.cacheDir, failoverProvider)
    }
}
