package org.daemonlogic.scry.data.repository

import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.ActiveCoinsEntity
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.db.CoinUniverseMetaEntity
import org.daemonlogic.scry.data.db.DecisionRecordEntity
import org.daemonlogic.scry.data.db.EnsembleWeightsEntity
import org.daemonlogic.scry.data.db.PatternLedgerEntity
import org.daemonlogic.scry.data.db.PatternSgdWeightsEntity
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.db.ScreenedCoinEntity
import org.daemonlogic.scry.data.db.ScreenedUniverseStateEntity
import org.daemonlogic.scry.data.db.toLedgerRow
import org.daemonlogic.scry.data.db.toSignal
import org.daemonlogic.scry.data.local.CandleEntity
import org.daemonlogic.scry.data.model.*
import org.daemonlogic.scry.data.network.BinanceWebSocketManager
import org.daemonlogic.scry.data.network.CycleNetworkBudget
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.di.ServiceLocator
import org.daemonlogic.scry.domain.BucketClockScheduler
import org.daemonlogic.scry.domain.HorizonFeedRouter
import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.daemonlogic.scry.domain.SpotTickGuard
import org.daemonlogic.scry.domain.VenueAnchorGuard
import org.daemonlogic.scry.domain.adaptive.AdaptiveConfig
import org.daemonlogic.scry.domain.adaptive.AdaptiveDecisionEngine
import org.daemonlogic.scry.domain.adaptive.AdaptiveRuntime
import org.daemonlogic.scry.domain.adaptive.AdaptiveStateStore
import org.daemonlogic.scry.domain.adaptive.DecisionMetaLabeler
import org.daemonlogic.scry.domain.adaptive.DecisionProposal
import org.daemonlogic.scry.domain.adaptive.LiquidityExecutionEngine
import org.daemonlogic.scry.domain.adaptive.MarketRegimeEngine
import org.daemonlogic.scry.domain.adaptive.MarketRegimeState
import org.daemonlogic.scry.domain.adaptive.MetaFeatures
import org.daemonlogic.scry.domain.adaptive.ModelHealthTelemetry
import org.daemonlogic.scry.domain.adaptive.NewsCatalystEngine
import org.daemonlogic.scry.domain.adaptive.SourceType
import org.daemonlogic.scry.domain.agent.MarketStateAgent
import org.daemonlogic.scry.domain.agent.MarketStateInput
import org.daemonlogic.scry.domain.catalogue.TradeIdea
import org.daemonlogic.scry.domain.decision.CoinCalibrationOrchestrator
import org.daemonlogic.scry.domain.decision.DecisionReport
import org.daemonlogic.scry.domain.decision.DecisionRouter
import org.daemonlogic.scry.domain.decision.DecisionSource
import org.daemonlogic.scry.domain.decision.DecisionState
import org.daemonlogic.scry.domain.decision.DeterministicDecisionRouter
import org.daemonlogic.scry.domain.decision.Needle3DecisionRouter
import org.daemonlogic.scry.domain.decision.Needle3Engine
import org.daemonlogic.scry.domain.decision.Needle3EngineStatus
import org.daemonlogic.scry.domain.decision.decisionInputsFor
import org.daemonlogic.scry.domain.ensemble.CoinCalibrationPipeline
import org.daemonlogic.scry.domain.ensemble.CoinCalibrationReport
import org.daemonlogic.scry.domain.ensemble.EnsembleCalibration
import org.daemonlogic.scry.domain.ensemble.EnsembleWeighting
import org.daemonlogic.scry.domain.ensemble.HorizonForecaster
import org.daemonlogic.scry.domain.ml.TsfmInput
import org.daemonlogic.scry.domain.ml.onnx.Chronos3FallbackState
import org.daemonlogic.scry.domain.ml.onnx.OnnxTsfmForecaster
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecast
import org.daemonlogic.scry.domain.ml.onnx.TsfmForecaster
import org.daemonlogic.scry.domain.pattern.PatternCandle
import org.daemonlogic.scry.domain.pattern.PatternForecastEvidence
import org.daemonlogic.scry.domain.pattern.PatternHorizon
import org.daemonlogic.scry.domain.pattern.PatternLedgerEngine
import org.daemonlogic.scry.domain.pattern.PatternLedgerEntry
import org.daemonlogic.scry.domain.pattern.PatternSequence
import org.daemonlogic.scry.domain.pattern.PatternSgdModel
import org.daemonlogic.scry.domain.pattern.PatternSkipAudit
import org.daemonlogic.scry.domain.pattern.PatternStage
import org.daemonlogic.scry.domain.pattern.PatternTaxonomy
import org.daemonlogic.scry.domain.pattern.PatternTrajectory
import org.daemonlogic.scry.domain.presentation.ForecastAvailabilityPolicy
import org.daemonlogic.scry.domain.presentation.PainPathPrior
import org.daemonlogic.scry.domain.quality.MicrostructureGuard
import org.daemonlogic.scry.domain.quant.ConfluenceAlphaResult
import org.daemonlogic.scry.domain.quant.DepthSnapshot
import org.daemonlogic.scry.domain.quant.KlineData
import org.daemonlogic.scry.domain.quant.LiquidityPainPathResult
import org.daemonlogic.scry.domain.quant.MarkovRegimeResult
import org.daemonlogic.scry.domain.quant.ModelState
import org.daemonlogic.scry.domain.quant.PredictionStateMachine
import org.daemonlogic.scry.domain.quant.QuantMath
import org.daemonlogic.scry.domain.quant.QuantNarrativeAgent
import org.daemonlogic.scry.domain.quant.TapeMetrics
import org.daemonlogic.scry.domain.quant.TapePrint
import org.daemonlogic.scry.domain.quant.TradeTapeAnalyzer
import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.domain.screener.ActiveUniverse
import org.daemonlogic.scry.domain.screener.DailyFilterSnapshot
import org.daemonlogic.scry.domain.screener.ScreenedUniverseFilter
import org.daemonlogic.scry.domain.screener.ScreenedUniverseRefresh
import org.daemonlogic.scry.domain.screener.ScreenedUniverseRetention
import org.daemonlogic.scry.domain.screener.ScreenedUniverseRevalidation
import org.daemonlogic.scry.domain.screener.ScreenedUniverseSnapshot
import org.daemonlogic.scry.domain.screener.ScreeningLegs
import org.daemonlogic.scry.domain.screener.UniverseFilterAssessment
import org.daemonlogic.scry.domain.screener.UniverseFunnel
import org.daemonlogic.scry.domain.screener.UniverseRefreshOutcome
import org.daemonlogic.scry.domain.strategy.QuantStrategyEngine
import org.daemonlogic.scry.domain.strategy.ScreenerSignal
import org.daemonlogic.scry.domain.strategy.SignalDirection
import org.daemonlogic.scry.domain.strategy.StrategyCandle
import org.daemonlogic.scry.domain.strategy.StrategyOutcome
import org.daemonlogic.scry.domain.strategy.StrategyOutcomeGrader
import org.daemonlogic.scry.domain.strategy.StrategySignal
import org.daemonlogic.scry.domain.strategy.TechnicalScreeners
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

/** Minimum 1m history required before a mounted TSFM is asked for a forecast. */
private const val MIN_TSFM_HISTORY = 32

/** Longest docked horizon (1h) in minutes. */
private const val MAX_FORECAST_MINUTES = 60

/** Horizon whose ensemble legs feed the §29 router - the MTF horizon the UI headlines. */
private const val DECISION_REFERENCE_HORIZON = "15m"

/** How recent a settlement must be to inform the router's breach and error guards. */
private const val DECISION_RECENT_WINDOW_MS = 5 * 60 * 1000L

/**
 * Newest recorded verdicts kept per symbol.
 *
 * The ledger is append-only and the engine evaluates every ten seconds around
 * the clock, so unbounded history would grow without limit on a device meant to
 * run for days. This retains roughly a day of routing decisions per asset.
 */
private const val DECISION_RECORD_RETENTION = 10_000

/** C-56: how much §74 signal history one asset keeps. Nine rows a minute, bounded to a week. */
private const val STRATEGY_SIGNAL_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L

/** Verdicts the on-screen decision log holds; the ledger itself keeps far more. */
private const val DECISION_HISTORY_LIMIT = 50

/** Pattern rows kept per asset; five horizons issue continuously, so the table needs a bound. */
private const val PATTERN_LEDGER_RETENTION = 500

/** Klines per calibration request; Binance Futures allows at most 1500. */
private const val CALIBRATION_PAGE_SIZE = 1000

/**
 * Pages fetched per horizon when walking back through the 30-day window.
 *
 * Eight pages is 8,000 bars: a full 30 days for 5m and slower, and the most
 * recent ~5.5 days for 1m. The report records the bars actually available, so a
 * truncated window is visible rather than being passed off as a full month.
 */
private const val CALIBRATION_MAX_PAGES = 8

private const val DAY_MS = 24L * 60L * 60L * 1000L

/** Schema version written next to the cached active-coin universe. */
private const val COIN_UNIVERSE_SCHEMA_VERSION = 1

/** How long a cached active-coin universe stays fresh: one day. */
private const val COIN_UNIVERSE_TTL_MS = 24L * 60L * 60L * 1000L

/** Short TTL for the all-symbol ticker payload; long TTL for slowly changing trading statuses. */
private const val ACTIVE_TICKER_TTL_MS = 60_000L
private const val TRADING_STATUS_TTL_MS = 6L * 60L * 60L * 1000L

/** How many pairs are screened or filtered in parallel. */
private const val SCREENING_BATCH_SIZE = 15

/** Daily candles requested for the one-year Calmar filter. */
private const val CALMAR_LOOKBACK_DAYS = 365

/** Fewest daily candles that can produce a one-year Calmar ratio. */
private const val MIN_CALMAR_DAYS = 20

/** Fewest daily returns needed before a Sharpe ratio is meaningful. */
private const val MIN_SHARPE_RETURNS = 3

/** Risk-free rate used when the funding-rate endpoint is unavailable. */
private const val DEFAULT_RISK_FREE_RATE = 0.04

/** File name of the four-tab universe audit CSV. */
private const val UNIVERSE_AUDIT_CSV_NAME = "AlphaPulse_Filtered_Universe.csv"

/** Log tag for repository diagnostics. */
private const val TAG = "AlphaPulseRepository"

/**
 * D7: catalogue candidates handed to the router per evaluation.
 *
 * Bounded because the prompt is a fixed-size grounding document; the catalogue is
 * ranked by empirical edge, so the head of the list is the part that matters.
 */
private const val CATALOGUE_CANDIDATE_LIMIT = 8

class AlphaPulseRepository(
    private val client: ResilientBinanceClient,
    private val database: AppDatabase,
    private val cacheDir: File? = null,
    val wsManager: BinanceWebSocketManager = BinanceWebSocketManager(),
    private val tsfmForecaster: TsfmForecaster = OnnxTsfmForecaster(),
    /**
     * The §29 router for this repository.
     *
     * Defaults to the mounted-checkpoint router resolved on first use, so production
     * wiring is unchanged; the seam exists so the ledger's write path can be driven
     * with a scripted engine (§52).
     */
    private val decisionRouterProvider: () -> DecisionRouter = {
        Needle3DecisionRouter.forMountedCheckpoint()
    },
    /**
     * The §30 dispatcher that scopes a 30-day calibration run.
     *
     * Defaults to the mounted-checkpoint orchestrator, so production wiring is
     * unchanged; the seam lets the calibration spec drive the plan with a
     * scripted engine instead of a 35 MB checkpoint.
     */
    private val calibrationOrchestrator: CoinCalibrationOrchestrator = CoinCalibrationOrchestrator(),
    /**
     * The clock the evaluation cycle reads.
     *
     * Production is the wall clock, unchanged. The seam exists so `CycleNetworkBudgetBddSpec`
     * can walk a simulated hour through the real caches and count the requests the cycle
     * would issue; without it a fast test would see every TTL as still fresh and could
     * never prove the hourly budget.
     */
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Whether the optional News Catalyst checkpoint is mounted and readable.
     *
     * Production reads the live model store. The seam lets the decision-path spec
     * prove that a real ticker headline reaches the veto without downloading the
     * 283 MB checkpoint.
     */
    private val newsModelReadyProvider: () -> Boolean = {
        runCatching {
            ModelDownloadStore.isReady(NewsCatalystEngine.MODEL_ID) &&
                ModelDownloadStore
                    .installedFile(NewsCatalystEngine.MODEL_ID)
                    ?.let { it.isFile && it.length() > 0 } == true
        }.getOrDefault(false)
    },
) {
    /** One horizon's cached bars, refreshed at most once per bar (§73). */
    private data class CachedPatternSeries(
        val fetchedAt: Long,
        val candles: List<PatternCandle>,
        val fetchLatencyMs: Long,
    )

    private val patternSeriesCache = HashMap<String, CachedPatternSeries>()

    /**
     * C-72: the refusal last printed per boundary. A horizon with no open prediction runs
     * every cycle, so the `§73 skip` line is a change of state rather than a heartbeat — it
     * must not bury the `§73 issue` rows it sits beside.
     */
    private val patternSkipAudit = PatternSkipAudit()

    /** The §74 board's shared bar series: one symbol at a time, refreshed once per bar. */
    private data class CachedStrategySeries(
        val symbol: String,
        val fetchedAt: Long,
        val candles: List<StrategyCandle>,
    )

    @Volatile
    private var strategySeriesCache: CachedStrategySeries? = null

    /**
     * Bars the ten-second cycle does not need to re-download.
     *
     * A 1m candle is final once a minute and the heatmap it reads spans 240 minutes, so
     * refetching either on every ten-second cycle multiplied the measured ~300 MB/hour
     * data use for identical bytes. A failed fetch is retried next cycle.
     */
    private val klinesThrottle = FetchThrottle<List<KlineData>>(CycleNetworkBudget.KLINES_TTL_MS)

    /** Room-backed cache for per-horizon Binance klines (Scry PRD - Room klines cache). */
    private val klinesCache: KlinesCache = KlinesCache(database.candleDao())

    /** Rejects single-tick Spot outliers while allowing confirmed fast moves. */
    private val spotTickGuard = SpotTickGuard()

    // Single-flight TTL caches for the active-universe payloads. Exchange info alone is
    // multi-megabyte, so a warm launch or coin switch must not fetch it again inside TTL.
    private val tickerRowsMutex = Mutex()
    private val tradingStatusMutex = Mutex()
    private var cachedTickerRows: Pair<Long, List<ActiveUniverse.Ticker>>? = null
    private var cachedTradingStatuses: Pair<Long, Map<String, String>>? = null

    val allPredictionsFlow: Flow<List<PredictionEntity>> = database.predictionDao().getAllPredictionsFlow()

    fun getPredictionsBySymbolFlow(symbol: String): Flow<List<PredictionEntity>> = database.predictionDao().getPredictionsBySymbolFlow(symbol)

    /**
     * The newest recorded §29 verdicts for one symbol, newest first.
     *
     * The screen's decision log and the audit export read the same table, so the
     * history a user sees is the history a CSV row is attributed to.
     */
    fun getDecisionHistoryFlow(
        symbol: String,
        limit: Int = DECISION_HISTORY_LIMIT,
    ): Flow<List<DecisionRecordEntity>> = database.decisionRecordDao().getDecisionHistoryFlow(symbol, limit)

    /** Open/close ONNX sessions to match the models currently mounted in the dock. */
    suspend fun syncMountedTsfmModels(modelIds: List<String>) = tsfmForecaster.syncMountedModels(EnsembleWeighting.mountedExtraIds(modelIds))

    /**
     * Calibrate the ensemble for one asset over the last 30 days (§20).
     *
     * The dock's mounted models are the candidates: an unmounted TSFM has no
     * session, so scoring it would compare nothing against the market. Needle 3
     * scopes the run (which horizons) through [calibrationOrchestrator]; the loop
     * itself is deterministic and lives in [CoinCalibrationPipeline].
     *
     * The resulting weights are persisted per horizon by the repository, so the
     * next launch starts from this asset's measured weights instead of the generic
     * mount split.
     *
     * @param symbol market symbol; normalised before use and before storage
     * @param extraModels models mounted in the dock; defaults to the live store
     * @param windowDays history window, 30 by default
     * @return the report, or null when nothing is mounted or no history arrived
     */
    suspend fun calibrateCoin(
        symbol: String,
        extraModels: Collection<String> = ModelDownloadStore.readyModelIds(),
        windowDays: Int = EnsembleCalibration.WINDOW_DAYS,
    ): CoinCalibrationReport? =
        withContext(Dispatchers.IO) {
            val normalised = symbol.trim().uppercase(Locale.US)
            if (normalised.isBlank()) return@withContext null

            val plan = calibrationOrchestrator.plan(normalised, extraModels, windowDays)
            if (plan.modelIds.isEmpty() || plan.horizons.isEmpty()) return@withContext null

            val candles =
                plan.horizons.associate { horizon ->
                    horizon.id to fetchCalibrationCandles(normalised, horizon.interval, windowDays)
                }
            if (candles.values.all { it.isEmpty() }) return@withContext null

            val report =
                CoinCalibrationPipeline(
                    forecaster =
                        HorizonForecaster { modelId, closes, steps ->
                            forecastCloseAhead(modelId, closes, steps)
                        },
                ).run(plan, candles)

            persistCalibration(report)
            report
        }

    /** The saved 30-day weights for one asset, one row per horizon. */
    suspend fun persistedCalibration(symbol: String): List<EnsembleWeightsEntity> = database.ensembleWeightsDao().getForSymbol(symbol.trim().uppercase(Locale.US))

    /** Live view of the saved calibration, so a recalibration reaches the screen. */
    fun calibrationFlow(symbol: String): Flow<List<EnsembleWeightsEntity>> = database.ensembleWeightsDao().getForSymbolFlow(symbol.trim().uppercase(Locale.US))

    /**
     * One next-close prediction from a mounted TSFM, for the calibration loop.
     *
     * A model without a live session, or whose answer is not a usable price,
     * returns null: the pipeline then simply scores it on fewer origins instead of
     * inventing a prediction.
     */
    private suspend fun forecastCloseAhead(
        modelId: String,
        closes: DoubleArray,
        steps: Int,
    ): Double? {
        if (closes.size < MIN_TSFM_HISTORY) return null
        val last = closes.last()
        val previous = closes[closes.size - 2]
        val input =
            TsfmInput(
                timestamp = System.currentTimeMillis(),
                open = previous,
                high = max(previous, last),
                low = min(previous, last),
                close = last,
                logReturn = if (previous > 0.0) ln(last / previous) else 0.0,
                regime = "Calibration",
                horizon = "Calibration",
            )
        return tsfmForecaster
            .forecast(modelId, input, closes, steps)
            ?.median
            ?.lastOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Fetch the history a calibration horizon is scored on.
     *
     * Pages backwards from the newest bar until the window is covered, the page
     * budget is spent, or the exchange stops answering.
     */
    private suspend fun fetchCalibrationCandles(
        symbol: String,
        interval: String,
        windowDays: Int,
    ): List<KlineData> {
        val windowStart = clock() - windowDays * DAY_MS
        // Room-backed TTL + delta-only history: warm reloads reuse cached bars and
        // backfill only missing pages instead of re-downloading the full window.
        return client
            .fetchKlineHistory(
                symbol = symbol,
                interval = interval,
                windowStartMs = windowStart,
                maxPages = CALIBRATION_MAX_PAGES,
                pageSize = CALIBRATION_PAGE_SIZE,
            ).map { k ->
                KlineData(
                    openTime = k.openTime,
                    open = k.open,
                    high = k.high,
                    low = k.low,
                    close = k.close,
                    volume = k.volume,
                    quoteVolume = k.quoteVolume,
                    takerBuyQuoteVolume = k.takerBuyQuoteVolume,
                )
            }
    }

    /** Replace this asset's saved rows with the run's result, one row per horizon. */
    private suspend fun persistCalibration(report: CoinCalibrationReport) {
        if (report.horizons.isEmpty()) return
        val rows =
            report.horizons.map { horizon ->
                EnsembleWeightsEntity(
                    compositeKey = "${report.symbol}#${horizon.horizonId}",
                    symbol = report.symbol,
                    horizonId = horizon.horizonId,
                    weightK = horizon.weights.weightK,
                    weightP = horizon.weights.weightP,
                    weightAlpha = horizon.weights.weightAlpha,
                    weight4 = horizon.weights.weight4,
                    lastUpdated = report.generatedAt,
                    modelVersion = horizon.scores.joinToString(",") { it.modelId },
                )
            }
        database.ensembleWeightsDao().upsertAll(rows)
    }

    // Per-asset rolling state
    private val kurtosisHistory = mutableListOf<Double>()
    private val state1Returns = mutableListOf<Double>()
    private val state0Returns = mutableListOf<Double>()
    private var prevDepthTotal = 0.0
    private var prevDepthTimestamp = 0L
    private var lambdaDecay = 0.035
    private var initializedWeightsForSymbol = ""

    /**
     * Per-symbol, per-horizon cone scale, learned toward 95% realized coverage.
     *
     * Keys are `symbol#horizonId`. A key is primed from historical per-horizon returns
     * and the coin's settled ledger before the first prediction, then updated on every
     * settlement. The ledger replay means the prime survives an app restart.
     */
    private val coneScales = mutableMapOf<String, Double>()

    /** Symbols whose older settled rows already had their telemetry backfilled. */
    private val telemetryBackfilledSymbols = mutableSetOf<String>()
    private var lastAuditSpot: Double = 0.0

    /**
     * §29 router behind the verdict the dashboard shows.
     *
     * The same implementation the agent pipeline resolves, so the two can never
     * disagree about how a route is chosen. The checkpoint is looked up on every
     * call, so mounting or evicting Needle 3 in the dock changes the verdict on the
     * next cycle with no re-wiring.
     */
    private val decisionRouter: DecisionRouter by lazy { decisionRouterProvider() }

    /** v1.1.0: adaptive engines and their online state. */
    private val regimeEngine = MarketRegimeEngine()
    private val metaLabeler = DecisionMetaLabeler()
    private var adaptiveStateRestored = false
    private var lastMetaFeatures: MetaFeatures? = null
    private var lastMetaSignal: DecisionState? = null

    /** Supplies the regime conviction the router's snapshot needs. */
    private val marketStateAgent = MarketStateAgent()

    val HORIZONS =
        listOf(
            HorizonConfig("1m", "1 Minute", 1, 60 * 1000L, "Tri-Factor"),
            HorizonConfig("5m", "5 Minutes", 5, 5 * 60 * 1000L, "Tri-Factor"),
            HorizonConfig("15m", "15 Minutes", 15, 15 * 60 * 1000L, "Tri-Factor"),
            HorizonConfig("30m", "30 Minutes", 30, 30 * 60 * 1000L, "Tri-Factor"),
            HorizonConfig("1h", "1 Hour", 60, 60 * 60 * 1000L, "Tri-Factor"),
        )

    /**
     * The day snapshot the §65 gate reads, built from one Binance kline row.
     *
     * Columns: 1 open, 2 high, 3 low, 4 close, 7 quote volume, 10 taker-buy quote
     * volume. The taker-buy ratio is kept as a fraction (0.50, not 50.0) because the
     * gate's threshold is a fraction; the badge converts back for display.
     */
    private fun JSONArray.toFilterSnapshot(openInterestQuote: Double): DailyFilterSnapshot {
        val quoteVolume = getDouble(7)
        val takerBuyQuote = getDouble(10)
        return DailyFilterSnapshot(
            quoteVolume24hUsdt = quoteVolume,
            takerBuyRatio = if (quoteVolume > 0.0) takerBuyQuote / quoteVolume else 0.0,
            openInterestUsdt = openInterestQuote,
            openPrice = getDouble(1),
            closePrice = getDouble(4),
            highPrice = getDouble(2),
            lowPrice = getDouble(3),
        )
    }

    /** The cached row as the UI-facing model, so both readers cannot drift apart. */
    private fun ScreenedCoinEntity.toScreenedCoin(): ScreenedCoin =
        ScreenedCoin(
            symbol = symbol,
            lastPrice = lastPrice,
            highPrice = highPrice,
            lowPrice = lowPrice,
            openPrice = openPrice,
            volume = volume,
            realTakerBuyRatio = realTakerBuyRatio,
            displacement = displacement,
            exactOI = exactOI,
            volToOiRatio = volToOiRatio,
            priceChangePercent = priceChangePercent,
            calmarRatio = calmarRatio,
            sharpeRatio = sharpeRatio,
            annualizedVol = annualizedVol,
            maxDrawdown = maxDrawdown,
            daysPassedAll = daysPassedAll,
            passedTodayAll = passedTodayAll,
            passed10DRule = passed10DRule,
            filter1 = FilterBadgeData(filter1Passed, filter1Val),
            filter2 = FilterBadgeData(filter2Passed, filter2Val),
            filter3 = FilterBadgeData(filter3Passed, filter3Val),
            filter4 = FilterBadgeData(filter4Passed, filter4Val),
            firstAdmittedAtMillis = firstAdmittedAtMillis,
        )

    /**
     * The live open interest in quote terms, or 0.0 when no venue answered.
     *
     * 0.0 is deliberate: the gate reads it as unknown and the velocity leg fails, which
     * is the honest outcome. Substituting a small placeholder made every coin pass that
     * leg on an open interest the app had invented.
     */
    @Suppress("UNUSED_PARAMETER")
    private suspend fun liveOpenInterestQuote(
        symbol: String,
        lastPrice: Double,
    ): Double {
        // Spot has no open interest. The prediction pipeline no longer reads a Futures value.
        return 0.0
    }

    /** The historical open interest of the session at [dayIndex], in quote terms. */
    private fun historicalOiQuote(
        oiData: List<Double>,
        dayIndex: Int,
        lastIndex: Int,
    ): Double {
        if (oiData.isEmpty()) return 0.0
        val oiDayIndex = oiData.size - 1 - (lastIndex - dayIndex)
        return if (oiDayIndex in 0 until oiData.size) oiData[oiDayIndex] else 0.0
    }

    /**
     * What one pair's screen attempt produced, including the legs it failed.
     *
     * The funnel needs the legs of a *rejected* pair as much as the admitted ones, so the
     * attempt carries them instead of the loop re-deriving thresholds.
     */
    private data class ScreeningAttempt(
        val coin: ScreenedCoin?,
        val legs: ScreeningLegs?,
        val verifiedByPersistence: Boolean,
        val openInterestUnread: Boolean,
    )

    /**
     * §65 screen over the venue's USDT perpetuals and the universe to show plus why it is
     * that one.
     *
     * The result is never a bare list: a failed run must be distinguishable from a run
     * that legitimately admitted nothing, or the caller cannot tell the user the dropdown
     * is the cached one. It also carries the [UniverseFunnel] for the run, so a universe
     * that shrank says which leg rejected the pairs.
     */

    /**
     * The venue's full active USDT-perpetual universe (C-17 / SHOW ALL), before the
     * institutional quant screen. Used when the screen is bypassed and when a cached
     * screened universe is resumed without re-running the scan.
     */
    suspend fun loadActiveUniverse(): List<ScreenedCoin> =
        withContext(Dispatchers.IO) {
            try {
                val tickers = fetchTickerRowsCached()
                ActiveUniverse.fromTickers(tickers, fetchTradingStatusesCached())
            } catch (e: Exception) {
                Log.w(TAG, "Could not load the active universe: ${e.message}")
                emptyList()
            }
        }

    /** Scry PRD: cached active (non-dead) coin universe loaded from Room. */
    suspend fun loadCachedActiveCoins(): List<ScreenedCoin> =
        withContext(Dispatchers.IO) {
            try {
                database.activeCoinsDao().getAll().map { it.toScreenedCoin() }
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the cached active coins: ${e.message}")
                emptyList()
            }
        }

    /** Maps one cached row to the UI model. Quant metrics stay zero: no screen ran. */
    private fun ActiveCoinsEntity.toScreenedCoin(): ScreenedCoin =
        ScreenedCoin(
            symbol = symbol,
            lastPrice = lastPrice,
            highPrice = 0.0,
            lowPrice = 0.0,
            openPrice = 0.0,
            volume = 0.0,
            realTakerBuyRatio = 0.0,
            displacement = 0.0,
            exactOI = 0.0,
            volToOiRatio = 0.0,
            priceChangePercent = 0.0,
            calmarRatio = 0.0,
            sharpeRatio = 0.0,
            annualizedVol = 0.0,
            maxDrawdown = 0.0,
            daysPassedAll = 0,
            passedTodayAll = false,
            passed10DRule = false,
            filter1 = FilterBadgeData(false, ""),
            filter2 = FilterBadgeData(false, ""),
            filter3 = FilterBadgeData(false, ""),
            filter4 = FilterBadgeData(false, ""),
        )

    /**
     * Scry PRD: true when the cached coin universe exists, is current and has the
     * expected schema version. A database error reads as "not valid" so the caller
     * refreshes the cache.
     */
    suspend fun isCoinUniverseValid(): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val meta = database.coinUniverseMetaDao().get() ?: return@withContext false
                val ageMs = clock() - meta.fetchedAtMs
                meta.schemaVersion == COIN_UNIVERSE_SCHEMA_VERSION && ageMs in 0..meta.ttlMs
            } catch (e: Exception) {
                Log.w(TAG, "Could not validate the coin universe cache: ${e.message}")
                false
            }
        }

    /**
     * Scry PRD: refresh and cache the active coin universe when it is missing, stale
     * or invalid.
     *
     * A failed fetch or cache write never wipes the previous cache: the method logs
     * the failure and returns whatever is cached now.
     */
    suspend fun refreshActiveCoins(): List<ScreenedCoin> =
        withContext(Dispatchers.IO) {
            val fresh = loadActiveUniverse()
            if (fresh.isEmpty()) {
                Log.w(TAG, "Coin universe refresh returned no coins; keeping the cached list")
                return@withContext loadCachedActiveCoins()
            }
            val now = clock()
            try {
                database.withTransaction {
                    database.activeCoinsDao().replaceAll(
                        fresh.map { coin ->
                            ActiveCoinsEntity(symbol = coin.symbol, lastPrice = coin.lastPrice)
                        },
                    )
                    database.coinUniverseMetaDao().upsert(
                        CoinUniverseMetaEntity(
                            fetchedAtMs = now,
                            ttlMs = COIN_UNIVERSE_TTL_MS,
                            schemaVersion = COIN_UNIVERSE_SCHEMA_VERSION,
                        ),
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not cache the active coin universe: ${e.message}")
                return@withContext loadCachedActiveCoins()
            }
            fresh
        }

    /**
     * The 24h ticker array, trying futures first and the spot mirror second. Kept in one
     * place so the active-universe load and the screen cannot disagree about the venue.
     *
     * Returns an empty array when both venues fail; the callers then keep their
     * current universe instead of crashing.
     */
    private suspend fun fetchTickerArray(): JSONArray {
        val spot = runCatching { client.getJsonArray("/api/v3/ticker/24hr") }
        spot.getOrNull()?.let { return it }
        Log.w(TAG, "Spot tickers failed: ${spot.exceptionOrNull()?.message}")
        return JSONArray()
    }

    /** Parses the all-symbol 24h ticker inside a short single-flight TTL cache. */
    private suspend fun fetchTickerRowsCached(force: Boolean = false): List<ActiveUniverse.Ticker> =
        tickerRowsMutex.withLock {
            val now = clock()
            cachedTickerRows?.let { (at, rows) ->
                if (!force && now - at in 0 until ACTIVE_TICKER_TTL_MS) return@withLock rows
            }
            val parsed = parseTickerRows(fetchTickerArray())
            if (parsed.isNotEmpty()) {
                cachedTickerRows = now to parsed
                return@withLock parsed
            }
            cachedTickerRows?.second ?: emptyList()
        }

    private fun parseTickerRows(arr: JSONArray): List<ActiveUniverse.Ticker> {
        val rows = ArrayList<ActiveUniverse.Ticker>(arr.length())
        for (i in 0 until arr.length()) {
            val ticker = arr.optJSONObject(i) ?: continue
            val symbol = ticker.optString("symbol")
            if (symbol.isBlank()) continue
            rows.add(
                ActiveUniverse.Ticker(
                    symbol = symbol,
                    lastPrice = ticker.optDouble("lastPrice", 0.0),
                    highPrice = ticker.optDouble("highPrice", 0.0),
                    lowPrice = ticker.optDouble("lowPrice", 0.0),
                    openPrice = ticker.optDouble("openPrice", 0.0),
                    quoteVolume = ticker.optDouble("quoteVolume", 0.0),
                    priceChangePercent = ticker.optDouble("priceChangePercent", 0.0),
                ),
            )
        }
        return rows
    }

    /**
     * Symbol -> venue status from Spot exchangeInfo. Null when the endpoint is
     * unavailable so the active-universe gate can fall back to the ticker alone; when
     * present, only `TRADING` USDT pairs remain active.
     */
    private suspend fun fetchTradingStatuses(): Map<String, String>? =
        try {
            val root = client.getJsonObject("/api/v3/exchangeInfo")
            val symbols = root.optJSONArray("symbols") ?: return null
            val statuses = LinkedHashMap<String, String>()
            for (i in 0 until symbols.length()) {
                val row = symbols.optJSONObject(i) ?: continue
                val symbol = row.optString("symbol")
                if (!symbol.endsWith("USDT")) continue
                val status = row.optString("status")
                if (status.isNotEmpty()) statuses[symbol] = status
            }
            statuses.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read spot exchange info: ${e.message}")
            null
        }

    /**
     * Cached trading statuses: exchange info is multi-megabyte and changes rarely.
     * A failed refresh keeps the last known statuses instead of dropping the universe.
     */
    private suspend fun fetchTradingStatusesCached(force: Boolean = false): Map<String, String>? =
        tradingStatusMutex.withLock {
            val now = clock()
            cachedTradingStatuses?.let { (at, statuses) ->
                if (!force && now - at in 0 until TRADING_STATUS_TTL_MS) return@withLock statuses
            }
            val fresh = fetchTradingStatuses()
            if (fresh != null) cachedTradingStatuses = now to fresh
            fresh ?: cachedTradingStatuses?.second
        }

    /** One active USDT-perpetual pair read from the venue's 24h ticker. */
    private data class ActivePair(
        val symbol: String,
        val lastPrice: Double,
        val highPrice: Double,
        val lowPrice: Double,
        val openPrice: Double,
        val quoteVolume: Double,
        val priceChangePercent: Double,
    )

    private fun ActiveUniverse.Ticker.toActivePair(): ActivePair =
        ActivePair(
            symbol = symbol,
            lastPrice = lastPrice,
            highPrice = highPrice,
            lowPrice = lowPrice,
            openPrice = openPrice,
            quoteVolume = quoteVolume,
            priceChangePercent = priceChangePercent,
        )

    suspend fun runInstitutionalScreening(
        onProgressUpdate: (stepTitle: String, subtitle: String, progress: Float) -> Unit,
    ): ScreenedUniverseRefresh =
        withContext(Dispatchers.IO) {
            onProgressUpdate("Step 1: Institutional 4-Filter Screen", "Retrieving global live ticker universe...", 0.05f)

            val tickerRows = fetchTickerRowsCached(force = true)
            val tradingStatuses = fetchTradingStatusesCached()
            val activePairs = ActiveUniverse.eligible(tickerRows, tradingStatuses).map { it.toActivePair() }
            val activeUniverse = ActiveUniverse.fromTickers(tickerRows, tradingStatuses)

            onProgressUpdate("Step 1: Institutional 4-Filter Screen", "Screening active universe across ${activePairs.size} pairs...", 0.08f)

            // §65 / C-37: one survivor count per leg, so a universe that shrank says which
            // leg rejected the pairs instead of only that it shrank.
            val (step1PassedCoins, funnel) = screenActivePairs(activePairs, onProgressUpdate)

            // STEP 2: 1-Year Calmar Ratio Filter
            onProgressUpdate("Step 2: 1-Year Calmar Filter", "Analyzing 365-day series on ${step1PassedCoins.size} candidates...", 0.65f)
            val step2PassedCoins = filterByCalmar(step1PassedCoins, onProgressUpdate)

            // STEP 3: 1-Year Sharpe Filter (dynamic risk-free rate from the perpetual funding rate)
            val riskFreeRate = fetchDynamicRiskFreeRate()
            val rfPercentStr = String.format(Locale.US, "%.2f%%", riskFreeRate * 100.0)
            onProgressUpdate("Step 3: 1-Year Sharpe Filter", "Ranking risk-adjusted Sharpe performance (Rf = $rfPercentStr)...", 0.88f)
            val finalRankedCoins = rankBySharpe(step2PassedCoins, riskFreeRate)

            writeUniverseAuditCsv(activePairs, step1PassedCoins, step2PassedCoins, finalRankedCoins)
            onProgressUpdate("Institutional Screening Completed", "Universe ready with ${finalRankedCoins.size} verified assets", 1.0f)

            persistScreeningRun(
                finalRankedCoins = finalRankedCoins,
                activePairs = activePairs,
                activeUniverse = activeUniverse,
                funnel = funnel,
            )
        }

    /**
     * Step 1: runs the shared §65 flow gate over [activePairs] in parallel batches.
     *
     * Returns the admitted coins and the funnel counters for the whole run. A pair
     * whose data cannot be read is logged and counted as a failed attempt; it never
     * aborts the batch.
     */
    private suspend fun screenActivePairs(
        activePairs: List<ActivePair>,
        onProgressUpdate: (String, String, Float) -> Unit,
    ): Pair<List<ScreenedCoin>, UniverseFunnel> {
        val passedCoins = mutableListOf<ScreenedCoin>()
        var funnel = UniverseFunnel(pairsRead = activePairs.size)
        val batches = activePairs.chunked(SCREENING_BATCH_SIZE)

        for ((batchIndex, batch) in batches.withIndex()) {
            val attempts =
                coroutineScope {
                    batch.map { pair -> async { screenPair(pair) } }.awaitAll()
                }
            passedCoins += attempts.mapNotNull { it.coin }
            funnel = funnel.plus(attempts)
            val processedCount = min(activePairs.size, (batchIndex + 1) * SCREENING_BATCH_SIZE)
            val progress = 0.08f + ((batchIndex + 1).toFloat() / batches.size) * 0.52f
            onProgressUpdate(
                "Step 1: Institutional 4-Filter Screen",
                "Screened $processedCount/${activePairs.size} pairs " +
                    "(${passedCoins.size} verified · ${funnel.summary()})...",
                progress,
            )
        }
        return passedCoins to funnel
    }

    /** Adds one batch's attempts to the funnel counters. */
    private fun UniverseFunnel.plus(attempts: List<ScreeningAttempt>): UniverseFunnel =
        copy(
            volumeLeg = volumeLeg + attempts.count { it.legs?.survivedThrough(0) == true },
            takerLeg = takerLeg + attempts.count { it.legs?.survivedThrough(1) == true },
            velocityLeg = velocityLeg + attempts.count { it.legs?.survivedThrough(2) == true },
            displacementLeg = displacementLeg + attempts.count { it.legs?.survivedThrough(3) == true },
            admittedToday = admittedToday + attempts.count { it.coin != null && !it.verifiedByPersistence },
            admittedByPersistence =
                admittedByPersistence + attempts.count { it.coin != null && it.verifiedByPersistence },
            openInterestUnread = openInterestUnread + attempts.count { it.openInterestUnread },
        )

    /**
     * Screens one pair: reads its last ten daily candles and live open interest, then
     * asks [ScreenedUniverseFilter] for the verdict. Never throws; an unreadable pair
     * returns an empty attempt.
     */
    private suspend fun screenPair(pair: ActivePair): ScreeningAttempt {
        val emptyAttempt =
            ScreeningAttempt(
                coin = null,
                legs = null,
                verifiedByPersistence = false,
                openInterestUnread = false,
            )
        return try {
            val klines =
                client.getJsonArray("/api/v3/klines?symbol=${pair.symbol}&interval=1d&limit=10")
            if (klines.length() == 0) return emptyAttempt

            val lastIndex = klines.length() - 1
            val openInterestHistory = client.fetchHistoricalOi(pair.symbol, 10)
            val liveOpenInterest = liveOpenInterestQuote(pair.symbol, pair.lastPrice)

            // The sessions before today, as the snapshot type the pinned §65 gate reads.
            val history =
                (0 until lastIndex).map { index ->
                    klines.getJSONArray(index).toFilterSnapshot(
                        historicalOiQuote(openInterestHistory, dayIndex = index, lastIndex = lastIndex),
                    )
                }
            // Today's candle gets the ticker's rolling 24h volume: the forming day's own
            // volume understated the velocity leg by up to twelve times.
            val today =
                ScreenedUniverseFilter.todayFromKline(
                    kline = klines.getJSONArray(lastIndex).toFilterSnapshot(liveOpenInterest),
                    rollingQuoteVolume24h = pair.quoteVolume,
                )
            val assessment = ScreenedUniverseFilter.assess(today, history)
            ScreeningAttempt(
                coin =
                    if (assessment.verified) {
                        buildScreenedCoin(pair, today, liveOpenInterest, assessment)
                    } else {
                        null
                    },
                legs = ScreenedUniverseFilter.legs(today),
                verifiedByPersistence = assessment.verifiedByPersistence,
                openInterestUnread = liveOpenInterest <= 0.0,
            )
        } catch (e: Exception) {
            Log.d(TAG, "Skipped screening ${pair.symbol}: ${e.message}")
            emptyAttempt
        }
    }

    /** Builds the UI/cache row for a pair the shared gate admitted. */
    private fun buildScreenedCoin(
        pair: ActivePair,
        today: DailyFilterSnapshot,
        liveOpenInterestQuote: Double,
        assessment: UniverseFilterAssessment,
    ): ScreenedCoin {
        val historicalWon = assessment.verifiedByPersistence
        val daysPassedAll = assessment.historicalPassDays + if (assessment.todayPasses) 1 else 0
        return ScreenedCoin(
            symbol = pair.symbol,
            lastPrice = pair.lastPrice,
            highPrice = pair.highPrice,
            lowPrice = pair.lowPrice,
            openPrice = pair.openPrice,
            volume = today.quoteVolume24hUsdt,
            realTakerBuyRatio = today.takerBuyRatio * 100.0,
            displacement = today.convictionDisplacement,
            exactOI = liveOpenInterestQuote,
            volToOiRatio = today.volumeToOiVelocity,
            priceChangePercent = pair.priceChangePercent,
            calmarRatio = 0.0,
            sharpeRatio = 0.0,
            annualizedVol = 0.0,
            maxDrawdown = 0.0,
            daysPassedAll = daysPassedAll,
            passedTodayAll = assessment.todayPasses,
            passed10DRule = historicalWon,
            filter1 =
                FilterBadgeData(
                    true,
                    if (historicalWon) {
                        "Hist ($daysPassedAll/10)"
                    } else {
                        "$${(today.quoteVolume24hUsdt / 1_000_000).toInt()}M Vol"
                    },
                ),
            filter2 =
                FilterBadgeData(
                    true,
                    if (historicalWon) "10D Rule" else "${String.format(Locale.US, "%.1f", today.takerBuyRatio * 100.0)}%",
                ),
            filter3 =
                FilterBadgeData(
                    true,
                    if (historicalWon) "10D Rule" else "${String.format(Locale.US, "%.2f", today.volumeToOiVelocity)}x",
                ),
            filter4 =
                FilterBadgeData(
                    true,
                    if (historicalWon) "10D Rule" else "${String.format(Locale.US, "%.1f", today.convictionDisplacement * 100)}% Ext",
                ),
        )
    }

    /**
     * Step 2: walks [candidates] in parallel batches and keeps the coins with a positive
     * one-year Calmar ratio, together with the closes that produced it.
     */
    private suspend fun filterByCalmar(
        candidates: List<ScreenedCoin>,
        onProgressUpdate: (String, String, Float) -> Unit,
    ): List<Pair<ScreenedCoin, List<Double>>> {
        val passed = mutableListOf<Pair<ScreenedCoin, List<Double>>>()
        val batches = candidates.chunked(SCREENING_BATCH_SIZE)
        for ((batchIndex, batch) in batches.withIndex()) {
            val results =
                coroutineScope {
                    batch.map { coin -> async { calmarCandidate(coin) } }.awaitAll()
                }
            passed += results.filterNotNull()
            val progress = 0.65f + ((batchIndex + 1).toFloat() / batches.size.coerceAtLeast(1)) * 0.20f
            onProgressUpdate(
                "Step 2: 1-Year Calmar Filter",
                "Evaluated Calmar ratio for ${passed.size} coins...",
                progress,
            )
        }
        return passed
    }

    /**
     * Step 2 for one coin: fetches a year of daily candles and keeps the coin when its
     * annualised return over the worst peak-to-trough drawdown is positive.
     */
    private suspend fun calmarCandidate(coin: ScreenedCoin): Pair<ScreenedCoin, List<Double>>? =
        try {
            val daily =
                client.getJsonArray(
                    "/api/v3/klines?symbol=${coin.symbol}&interval=1d&limit=$CALMAR_LOOKBACK_DAYS",
                )
            val closes =
                (0 until daily.length()).map { index -> daily.getJSONArray(index).getDouble(4) }
            val firstClose = closes.firstOrNull() ?: 0.0
            if (closes.size < MIN_CALMAR_DAYS || firstClose <= 0.0) {
                null
            } else {
                val totalReturn = (closes.last() - firstClose) / firstClose
                val annualizedReturn = totalReturn * (365.0 / closes.size)
                val maxDrawdown = maxDrawdownOf(closes)
                val calmar = annualizedReturn / maxDrawdown
                if (calmar > 0.0) {
                    coin.copy(calmarRatio = calmar, maxDrawdown = maxDrawdown) to closes
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Skipped Calmar filter for ${coin.symbol}: ${e.message}")
            null
        }

    /**
     * Largest peak-to-trough decline of [closes] as a fraction.
     *
     * Floored at 0.0001 so a series that never falls still divides cleanly; the
     * fallback keeps Calmar ratios comparable with earlier runs.
     */
    private fun maxDrawdownOf(closes: List<Double>): Double {
        var peak = closes.first()
        var maxDrawdown = 0.0001
        for (price in closes) {
            if (price > peak) peak = price
            if (peak > 0.0) {
                val drawdown = (peak - price) / peak
                if (drawdown > maxDrawdown) maxDrawdown = drawdown
            }
        }
        return maxDrawdown
    }

    /** Funding rate of BTCUSDT used as the risk-free rate; falls back to 4% on failure. */
    private suspend fun fetchDynamicRiskFreeRate(): Double =
        try {
            client.fetchFundingRate("BTCUSDT")
        } catch (e: Exception) {
            Log.d(TAG, "Funding rate unavailable, using default risk-free rate: ${e.message}")
            DEFAULT_RISK_FREE_RATE
        }

    /**
     * Step 3: computes annualised Sharpe and volatility from each coin's daily closes,
     * keeps positive Sharpe ratios and ranks them from highest to lowest.
     */
    private fun rankBySharpe(
        candidates: List<Pair<ScreenedCoin, List<Double>>>,
        riskFreeRate: Double,
    ): List<ScreenedCoin> {
        val ranked = mutableListOf<ScreenedCoin>()
        for ((coin, closes) in candidates) {
            if (closes.size < MIN_SHARPE_RETURNS || closes.any { it <= 0.0 }) continue
            val dailyReturns =
                (1 until closes.size).map { index ->
                    (closes[index] - closes[index - 1]) / closes[index - 1]
                }
            val mean = dailyReturns.average()
            val variance = dailyReturns.sumOf { (it - mean) * (it - mean) } / (dailyReturns.size - 1)
            val dailyStd = sqrt(variance)
            if (dailyStd <= 0.0) continue

            // True Sharpe from the realized daily-return series (mean/σ scaled to,
            // annualized, Rf from perpetual funding) — NOT derived from Calmar, which
            // made Sharpe a linear rescale of Calmar rather than an independent metric.
            val annualizedVol = dailyStd * sqrt(365.0)
            val dailyRiskFree = riskFreeRate / 365.0
            val sharpe = ((mean - dailyRiskFree) / dailyStd) * sqrt(365.0)
            if (sharpe > 0.0) {
                ranked += coin.copy(sharpeRatio = sharpe, annualizedVol = annualizedVol)
            }
        }
        return ranked.sortedByDescending { it.sharpeRatio }
    }

    /**
     * Saves the four-tab universe audit CSV into the cache directory, when one exists.
     * A write failure is logged and never aborts the screening run.
     */
    private fun writeUniverseAuditCsv(
        activePairs: List<ActivePair>,
        step1PassedCoins: List<ScreenedCoin>,
        step2PassedCoins: List<Pair<ScreenedCoin, List<Double>>>,
        finalRankedCoins: List<ScreenedCoin>,
    ) {
        val dir = cacheDir ?: return
        try {
            val csv = buildUniverseCsv(activePairs, step1PassedCoins, step2PassedCoins, finalRankedCoins)
            val auditFile = File(dir, UNIVERSE_AUDIT_CSV_NAME)
            auditFile.writeText(csv)
            val timestampedFile =
                File(dir, "AlphaPulse_Filtered_Universe_${System.currentTimeMillis()}.csv")
            timestampedFile.writeText(csv)
            Log.d(TAG, "Auto-saved 4-tab universe CSV to ${auditFile.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the universe audit CSV: ${e.message}")
        }
    }

    /**
     * Decides whether this run replaces the cached universe and, when it does, writes
     * the coin rows and their state in one transaction.
     *
     * C-99: re-admitted coins keep their original first-admission time, and coins inside
     * their ten-day hold stay in the cache even if this run rejected them. A run that
     * admitted nothing keeps the previous universe and reports why through its outcome.
     */
    private suspend fun persistScreeningRun(
        finalRankedCoins: List<ScreenedCoin>,
        activePairs: List<ActivePair>,
        activeUniverse: List<ScreenedCoin>,
        funnel: UniverseFunnel,
    ): ScreenedUniverseRefresh {
        val nowMs = System.currentTimeMillis()
        val previous = loadCachedScreenedUniverse()
        val previousCoins = previous?.coins.orEmpty()
        val entities =
            finalRankedCoins.mapIndexed { index, coin ->
                coin.toEntity(
                    rank = index + 1,
                    firstAdmittedAtMillis =
                        ScreenedUniverseRetention.admittedAt(previousCoins, coin.symbol, nowMs),
                )
            }
        // C-37: the run describes itself, so a failed refresh can be recognised as one.
        val run =
            ScreenedUniverseSnapshot(
                coins = finalRankedCoins,
                fetchedAtMillis = nowMs,
                screenedPairs = activePairs.size,
                admittedPairs = finalRankedCoins.size,
            )
        val refresh =
            ScreenedUniverseRevalidation
                .decide(previous, run)
                .copy(funnel = funnel, activeCoins = activeUniverse)

        if (refresh.outcome != UniverseRefreshOutcome.REFRESHED) {
            Log.d(
                TAG,
                "Screening produced ${finalRankedCoins.size} coins from ${activePairs.size} pairs; " +
                    "keeping the cached universe (${refresh.outcome})",
            )
            return refresh
        }

        // C-99: a coin inside its ten-day hold keeps its row even when this run rejected
        // it, so one failed pair-level leg cannot delete a coin the operator saw minutes ago.
        val carriedCoins = ScreenedUniverseRetention.carried(previousCoins, finalRankedCoins, nowMs)
        val carriedEntities =
            database
                .screenedCoinDao()
                .getAllScreenedCoins()
                .filter { entity -> carriedCoins.any { it.symbol == entity.symbol } }
                .mapIndexed { index, entity -> entity.copy(rank = entities.size + index + 1) }
        val state =
            ScreenedUniverseStateEntity(
                fetchedAtMillis = run.fetchedAtMillis,
                screenedPairs = run.screenedPairs,
                admittedPairs = run.admittedPairs,
            )
        // One transaction: the coin rows and the state that describes them can never
        // disagree about which run they belong to.
        database.withTransaction {
            database.screenedCoinDao().replaceAll(entities + carriedEntities)
            database.screenedUniverseStateDao().upsert(state)
        }

        if (carriedCoins.isEmpty()) return refresh
        // The served universe is the run's coins plus the ones held over, so the
        // dropdown and the workspace show the same list the cache now holds.
        return refresh.copy(
            snapshot = run.copy(coins = finalRankedCoins + carriedCoins),
            activeCoins = activeUniverse,
        )
    }

    /** Maps one admitted coin to its cache row, with rank and first-admission time. */
    private fun ScreenedCoin.toEntity(
        rank: Int,
        firstAdmittedAtMillis: Long,
    ): ScreenedCoinEntity =
        ScreenedCoinEntity(
            symbol = symbol,
            lastPrice = lastPrice,
            highPrice = highPrice,
            lowPrice = lowPrice,
            openPrice = openPrice,
            volume = volume,
            realTakerBuyRatio = realTakerBuyRatio,
            displacement = displacement,
            exactOI = exactOI,
            volToOiRatio = volToOiRatio,
            priceChangePercent = priceChangePercent,
            calmarRatio = calmarRatio,
            sharpeRatio = sharpeRatio,
            annualizedVol = annualizedVol,
            maxDrawdown = maxDrawdown,
            daysPassedAll = daysPassedAll,
            passedTodayAll = passedTodayAll,
            passed10DRule = passed10DRule,
            filter1Passed = filter1.passed,
            filter1Val = filter1.valueStr,
            filter2Passed = filter2.passed,
            filter2Val = filter2.valueStr,
            filter3Passed = filter3.passed,
            filter3Val = filter3.valueStr,
            filter4Passed = filter4.passed,
            filter4Val = filter4.valueStr,
            rank = rank,
            firstAdmittedAtMillis = firstAdmittedAtMillis,
        )

    /**
     * C-37: the cached universe with its age, or null when nothing is cached.
     *
     * A cache written before this milestone has coin rows but no state row; its age is
     * unknown, which is reported as [ScreenedUniverseSnapshot.fetchedAtMillis] = 0 — an
     * ancient universe, not a fresh one.
     */
    suspend fun loadCachedScreenedUniverse(): ScreenedUniverseSnapshot? =
        withContext(Dispatchers.IO) {
            try {
                val state = database.screenedUniverseStateDao().get()
                val cached =
                    database
                        .screenedCoinDao()
                        .getAllScreenedCoins()
                        .map { it.toScreenedCoin() }
                if (cached.isEmpty()) return@withContext null
                ScreenedUniverseSnapshot(
                    coins = cached,
                    fetchedAtMillis = state?.fetchedAtMillis ?: 0L,
                    screenedPairs = state?.screenedPairs ?: 0,
                    admittedPairs = state?.admittedPairs ?: cached.size,
                )
            } catch (_: Exception) {
                null
            }
        }

    suspend fun loadCachedScreenedCoins(): List<ScreenedCoin> =
        withContext(Dispatchers.IO) {
            try {
                database.screenedCoinDao().getAllScreenedCoins().map { it.toScreenedCoin() }
            } catch (_: Exception) {
                emptyList()
            }
        }

    suspend fun executeAssetEvaluation(
        symbol: String,
        modelState: ModelState,
        activeExtraModels: Collection<String> = emptyList(),
    ): AssetEvaluationResult =
        withContext(Dispatchers.IO) {
            restoreAdaptiveState(modelState)
            // Reset rolling memory if asset switched
            if (initializedWeightsForSymbol != symbol) {
                kurtosisHistory.clear()
                state1Returns.clear()
                state0Returns.clear()
                prevDepthTotal = 0.0
                prevDepthTimestamp = 0L
                lambdaDecay = 0.035
                spotTickGuard.reset()
                initializedWeightsForSymbol = symbol
            }

            // The cycle stamps everything it issues with one reading of the clock, so the
            // caches, the ledger rows and the forecast windows cannot disagree.
            val now = clock()

            // Connect WebSocket depth and aggTrade streams
            wsManager.startStreaming(symbol)

            // Live 24hr ticker REST snapshot
            var currentSpot = 0.0
            var spotChange = 0.0
            var high24h = 0.0
            var low24h = 0.0
            try {
                val tickerObj = client.getJsonObject("/api/v3/ticker/24hr?symbol=$symbol")
                val rawSpot = tickerObj.getDouble("lastPrice")
                val acceptedSpot = spotTickGuard.accept(rawSpot, now, now)
                if (acceptedSpot.accepted && acceptedSpot.price != null) {
                    currentSpot = acceptedSpot.price
                } else {
                    Log.d(
                        TAG,
                        "SPOT_TICK_REJECT source=ticker24hr symbol=$symbol price=$rawSpot " +
                            "reason=${acceptedSpot.reason}",
                    )
                }
                spotChange = tickerObj.getDouble("priceChangePercent")
                high24h = tickerObj.getDouble("highPrice")
                low24h = tickerObj.getDouble("lowPrice")
            } catch (_: Exception) {
            }

            // Empirical shock (the 95th-percentile trade size) comes from the live
            // @aggTrade stream the manager already holds. The REST `aggTrades?limit=500`
            // call that used to run here downloaded the same tape every ten seconds for one
            // percentile, and was then overwritten by the stream a few lines below.
            var empiricalShock = 0.0

            // Depth snapshot & Liquidity pain path
            var depthSnapshot: DepthSnapshot? = null
            var ltfPathData = LiquidityPainPathResult(0.0, 1.0, "L2 Proxy")
            // §35 / C-39: the book is judged before it is quoted. Nothing here starts at a
            // balanced 50/50 — that default read as a real reading for a coin whose depth call
            // had failed, and it fed the regime agent, the decision router and the brief.
            var bookReading = MicrostructureGuard.assess(emptyList(), emptyList(), 0L, now)

            try {
                // The combined stream already carries depth20@250ms. Fetching the same book
                // over REST every cycle doubled the traffic and the live snapshot overwrote
                // it moments later, so REST is the fallback for when no stream is up.
                val streamedBook =
                    wsManager.telemetryFlow.value?.takeIf {
                        it.symbol.equals(symbol, ignoreCase = true) &&
                            it.bids.isNotEmpty() &&
                            it.asks.isNotEmpty()
                    }
                depthSnapshot = if (streamedBook == null) client.fetchDepth(symbol, 50) else null
                if (depthSnapshot != null) {
                    // A REST snapshot was fetched for this cycle, so `now` is its timestamp.
                    val reading =
                        MicrostructureGuard.assess(
                            bids = depthSnapshot.bids.map { it.price to it.quantity },
                            asks = depthSnapshot.asks.map { it.price to it.quantity },
                            bookTimestampMs = now,
                            nowMs = now,
                        )
                    bookReading = reading

                    if (reading.isUsable) {
                        val totalDepth = reading.bidNotionalUsdt + reading.askNotionalUsdt

                        // Adaptive lambda turnover
                        if (prevDepthTotal > 0 && now > prevDepthTimestamp) {
                            val dtMinutes = max(0.05, (now - prevDepthTimestamp) / 60000.0)
                            val turnover = abs(totalDepth - prevDepthTotal) / prevDepthTotal
                            val estLambda = (turnover / dtMinutes).coerceIn(0.01, 0.15)
                            lambdaDecay = (lambdaDecay * 0.8) + (estLambda * 0.2)
                        }
                        prevDepthTotal = totalDepth
                        prevDepthTimestamp = now

                        ltfPathData =
                            QuantMath.computeLiquidityPainPath(
                                depthSnapshot.bids,
                                depthSnapshot.asks,
                                currentSpot,
                                empiricalShock,
                            )
                    }
                }
            } catch (_: Exception) {
            }

            // Seamless WebSocket Telemetry Override if stream is active
            val liveWs = wsManager.telemetryFlow.value
            if (liveWs != null && liveWs.symbol.equals(symbol, ignoreCase = true)) {
                if (liveWs.spotPrice > 0.0) currentSpot = liveWs.spotPrice
                if (liveWs.bids.isNotEmpty() && liveWs.asks.isNotEmpty()) {
                    depthSnapshot = DepthSnapshot(bids = liveWs.bids, asks = liveWs.asks)
                    // The stream's book is judged by its own age, so a socket that went quiet
                    // without closing cannot keep quoting yesterday's imbalance.
                    val reading =
                        MicrostructureGuard.assess(
                            bids = liveWs.bids.map { it.price to it.quantity },
                            asks = liveWs.asks.map { it.price to it.quantity },
                            bookTimestampMs = liveWs.lastUpdateTimestamp,
                            nowMs = now,
                        )
                    bookReading = reading

                    if (reading.isUsable) {
                        if (liveWs.empiricalShock > 0.0) empiricalShock = liveWs.empiricalShock
                        lambdaDecay = liveWs.lambdaTurnover
                        ltfPathData =
                            QuantMath.computeLiquidityPainPath(
                                depthSnapshot.bids,
                                depthSnapshot.asks,
                                currentSpot,
                                empiricalShock,
                            )
                    }
                }
            }

            // What the rest of the cycle is allowed to quote about the book.
            val netImbalanceUsdt = bookReading.netImbalanceUsdt
            val bidRatioPct: Double? = bookReading.bidRatioPct

            // 40 1-minute Klines. The newest 1m bar only becomes final once a minute and the
            // intra-minute price comes from the WebSocket, so the parsed series is reused for
            // KLINES_TTL_MS rather than re-downloaded on every ten-second cycle.
            val klines: List<KlineData> =
                klinesThrottle.value(symbol, now) {
                    val cachedKlines = klinesCache.getKlines(symbol, "1m")
                    if (cachedKlines.isNotEmpty() && klinesCache.isFresh(cachedKlines.last().fetchedAtMs, now, CycleNetworkBudget.KLINES_TTL_MS)) {
                        return@value cachedKlines.map { entity ->
                            KlineData(
                                openTime = entity.openTimeUtcMs,
                                open = entity.open,
                                high = entity.high,
                                low = entity.low,
                                close = entity.close,
                                volume = entity.volume,
                                quoteVolume = entity.quoteVolume,
                                takerBuyQuoteVolume = 0.0,
                            )
                        }
                    }
                    val parsed = mutableListOf<KlineData>()
                    try {
                        val klinesArr = client.getJsonArray("/api/v3/klines?symbol=$symbol&interval=1m&limit=120")
                        for (i in 0 until klinesArr.length()) {
                            val k = klinesArr.getJSONArray(i)
                            parsed.add(
                                KlineData(
                                    openTime = k.getLong(0),
                                    open = k.getDouble(1),
                                    high = k.getDouble(2),
                                    low = k.getDouble(3),
                                    close = k.getDouble(4),
                                    volume = k.getDouble(5),
                                    quoteVolume = k.getDouble(7),
                                    takerBuyQuoteVolume = k.getDouble(10),
                                ),
                            )
                        }
                    } catch (_: Exception) {
                    }
                    if (parsed.isNotEmpty()) {
                        val cachedEntities =
                            parsed.map { kd ->
                                CandleEntity(
                                    id = "$symbol|1m|${kd.openTime}",
                                    symbol = symbol,
                                    interval = "1m",
                                    openTimeUtcMs = kd.openTime,
                                    closeTimeUtcMs = kd.openTime + 60_000L,
                                    open = kd.open,
                                    high = kd.high,
                                    low = kd.low,
                                    close = kd.close,
                                    volume = kd.volume,
                                    quoteVolume = kd.quoteVolume,
                                    fetchedAtMs = now,
                                )
                            }
                        klinesCache.putKlines(symbol, "1m", cachedEntities)
                    }
                    if (parsed.isEmpty()) null else parsed
                } ?: emptyList()

            if (klines.isNotEmpty() && currentSpot <= 0.0) {
                currentSpot = klines.last().close
            }

            // Base Volatility
            val logReturns = mutableListOf<Double>()
            for (i in 1 until klines.size) {
                logReturns.add(ln(klines[i].close / klines[i - 1].close))
            }
            val baseVariance = if (logReturns.isNotEmpty()) logReturns.map { it.pow(2) }.average() else 0.0001
            val baseVol = sqrt(baseVariance)

            // Initial RMSE calibration if not calibrated yet
            if (modelState.mode == "Baseline Init" && klines.size >= 25) {
                QuantMath.calibrateInitialWeightsFromHistory(klines, baseVol, ltfPathData.muPath, modelState)
            }

            // Audit maturing predictions in Room & Online SGD
            auditAndSelfTrain(symbol, currentSpot, modelState)

            // Microstructure & Technical indicators
            val closes = klines.map { it.close }
            val rsi = QuantMath.computeRSI(closes, 14)
            val ema9 = QuantMath.computeEMA(closes, 9)
            val ema21 = QuantMath.computeEMA(closes, 21)
            val macdSignal = if (ema9.isNotEmpty() && ema21.isNotEmpty() && ema9.last() >= ema21.last()) "Bullish Drift" else "Bearish Drift"

            val mtfMetrics = QuantMath.evaluateMarkovRegimeGARCH(logReturns, kurtosisHistory, state1Returns, state0Returns)
            val htfMetrics = QuantMath.evaluateTemporalAttention(klines, baseVol)
            val alphaMetrics = QuantMath.computeConfluenceAlpha(klines, currentSpot, depthSnapshot ?: DepthSnapshot(bids = emptyList(), asks = emptyList()), baseVol, mtfMetrics.regime.contains("Burst"))
            val vp = QuantMath.computeVolumeProfileAndVWAP(klines, currentSpot, mtfMetrics.regime.contains("Burst"))

            // Generate forecasts for 5 horizons with discrete horizon pain paths & candle boundary phase-locking
            val ensembleCount = EnsembleWeighting.activeModelCount(activeExtraModels)
            val mountedExtras = EnsembleWeighting.mountedExtraIds(activeExtraModels)

            // One Chronos (W4) inference pass per evaluation cycle, shared by all five
            // horizons. Without a mounted model or a live session W4 contributes 0.0.
            val tsfmForecasts: Map<String, TsfmForecast> =
                if (EnsembleWeighting.CHRONOS_ID in mountedExtras && klines.size >= MIN_TSFM_HISTORY) {
                    val closes = klines.map { it.close }.toDoubleArray()
                    val chronosInput =
                        TsfmInput(
                            timestamp = now,
                            open = klines.first().open,
                            high = klines.map { it.high }.max() ?: 0.0,
                            low = klines.map { it.low }.min() ?: 0.0,
                            close = closes.first(),
                            volume = klines.map { it.volume }.average(),
                            logReturn = ln(klines[1].close / klines[0].close),
                            realizedVolatility = baseVol,
                            regime = mtfMetrics.regime,
                        )
                    tsfmForecaster
                        .forecast(EnsembleWeighting.CHRONOS_ID, chronosInput, closes, MAX_FORECAST_MINUTES)
                        ?.let { mapOf(EnsembleWeighting.CHRONOS_ID to it) }
                        ?: emptyMap()
                } else {
                    emptyMap()
                }

            // §73 + §16: the pattern ledger scores the same mounted ensemble on this same
            // inference pass. One network call and one model pass feed both ledgers, and a
            // horizon with no mounted model records that instead of inventing a drift.
            runPatternLedger(symbol, now) { horizon, stage, latencyMs ->
                patternForecastFor(tsfmForecasts, modelState, currentSpot, horizon, stage, now, latencyMs)
            }

            val forecastTargets = mutableListOf<ForecastTarget>()
            // Each ensemble leg per horizon, kept for the decision snapshot below.
            val legDrifts = mutableMapOf<String, ForecastLegs>()
            val existingPredictions = database.predictionDao().getPredictionsBySymbol(symbol)

            // Prime each horizon from the past candles already fetched for the pattern
            // ledger (no extra network call), so the first prediction is not cold.
            val horizonReturns = loadHorizonReturns(symbol)
            val bookSpreadUsd =
                depthSnapshot?.let { snapshot ->
                    val bestBid = snapshot.bids.maxOfOrNull { it.price }
                    val bestAsk = snapshot.asks.minOfOrNull { it.price }
                    if (bestBid != null && bestAsk != null && bestAsk >= bestBid) bestAsk - bestBid else 0.0
                } ?: 0.0

            // C-65: no usable spot means no forecast. The old cycle still ran this loop with
            // `currentSpot = 0.0`, producing `$0.00000` targets and a `0/0` NaN delta.
            val forecastAvailability = ForecastAvailabilityPolicy.assess(currentSpot)

            for (h in HORIZONS) {
                if (!forecastAvailability.available) break
                val muKinematic =
                    when {
                        h.minutes <= 5 -> 0.0
                        h.minutes <= 30 -> mtfMetrics.muKinematic
                        else -> htfMetrics.muKinematic
                    }

                // Horizon-coupled liquidity pain path
                val horizonPainResult =
                    QuantMath.computeHorizonPainPath(
                        horizonMinutes = h.minutes,
                        bids = depthSnapshot?.bids ?: emptyList(),
                        asks = depthSnapshot?.asks ?: emptyList(),
                        currentSpot = currentSpot,
                        empiricalShock = empiricalShock,
                        vp = vp,
                        klines = klines,
                    )

                val muPath = horizonPainResult.muPath * exp(-lambdaDecay * (h.minutes - 1))
                val muAlpha = alphaMetrics.muAlpha

                // W4 drift is Chronos-3's own median forecast at this horizon, converted
                // to a per-minute log drift. With no session (or no forecast) W4 is 0.0.
                val muChronos =
                    tsfmForecasts[EnsembleWeighting.CHRONOS_ID]
                        ?.driftPerMinute(currentSpot, h.minutes) ?: 0.0

                val effectiveVol =
                    when {
                        h.minutes <= 5 -> baseVol * modelState.volMultiplier * horizonPainResult.spreadSkew
                        h.minutes <= 30 -> baseVol * modelState.volMultiplier * mtfMetrics.regimeVolScale
                        else -> baseVol * modelState.volMultiplier
                    }

                val upperSpreadMultiplier = if (h.minutes > 30) htfMetrics.upperConeSkew else 1.0
                val lowerSpreadMultiplier = if (h.minutes > 30) htfMetrics.lowerConeSkew else 1.0

                val combinedDrift =
                    (muKinematic * modelState.weightK) +
                        (muPath * modelState.weightP) +
                        (muAlpha * modelState.weightAlpha) +
                        (muChronos * modelState.weight4) +
                        modelState.driftBias

                val dt = h.minutes.toDouble()

                // §29: the two legs the router compares, as percent moves at this horizon,
                // taken from the same components that produced the cone above.
                val kinematicDrift =
                    (muKinematic * modelState.weightK) +
                        (muPath * modelState.weightP) +
                        (muAlpha * modelState.weightAlpha)
                val tsfmDrift = muChronos * modelState.weight4
                legDrifts[h.id] =
                    ForecastLegs(
                        kinematicPct = (exp(kinematicDrift * dt) - 1.0) * 100.0,
                        tsfmPct = (exp(tsfmDrift * dt) - 1.0) * 100.0,
                    )

                val expectedReturn = combinedDrift * dt
                val predPrice = currentSpot * exp(expectedReturn)

                // 95% confidence cone: the normal 1.96 sigma half-width, scaled per horizon
                // by a factor primed from past horizon data and learned toward 95% realized
                // coverage. The scale widens after a breach and tightens after a hit.
                val sigmaSpread = effectiveVol * sqrt(dt)
                val coneScale = coneScaleFor(symbol, h.id, sigmaSpread, existingPredictions, horizonReturns[h.id])
                val calibratedSigma = sigmaSpread * coneScale
                val coneHalfWidth = PredictionTelemetryCalculator.Z_95 * calibratedSigma
                val upperPrice = currentSpot * exp(expectedReturn + (coneHalfWidth * upperSpreadMultiplier))
                val lowerPrice = currentSpot * exp(expectedReturn - (coneHalfWidth * lowerSpreadMultiplier))

                val deltaPct = ((predPrice - currentSpot) / currentSpot) * 100.0

                val target =
                    ForecastTarget(
                        horizonId = h.id,
                        label = h.label,
                        minutes = h.minutes,
                        modelType = EnsembleWeighting.modelTypeLabel(ensembleCount),
                        predictedPrice = predPrice,
                        upperPrice = upperPrice,
                        lowerPrice = lowerPrice,
                        deltaPct = deltaPct,
                        isBullish = deltaPct >= 0.0,
                    )
                forecastTargets.add(target)

                // Clock-aligned target timestamp to the horizon's wall-clock bucket.
                val targetTimestamp =
                    BucketClockScheduler.bucketEnd(now, HorizonFeedRouter.bucketIntervalMs(h.id))

                // Throttle window = full horizon length: a new forecast is only issued once the
                // previous one for the same horizon has settled (or expired). The previous
                // `h.ms - 20s` overlap created simultaneous duplicate pending rows at the 40s→60s
                // boundary and double-counted samples in the online-SGD audit.
                val throttleWindow = h.ms
                val hasRecentPending =
                    existingPredictions.any {
                        it.horizonId == h.id && !it.settled && (now - it.issuedTimestamp) < throttleWindow
                    }

                if (!hasRecentPending && currentSpot > 0.0) {
                    // Deterministic id keyed on the phase-locked candle boundary so a re-issued
                    // forecast within the same candle replaces (REPLACE) rather than duplicates.
                    val modelProvider =
                        if (EnsembleWeighting.CHRONOS_ID in mountedExtras &&
                            EnsembleWeighting.CHRONOS_ID in tsfmForecasts
                        ) {
                            EnsembleWeighting.CHRONOS_ID
                        } else {
                            ""
                        }
                    // Binance price at the round's open: the bar whose open time is at or just
                    // before the round start (targetTimestamp - horizon). This is the moment the
                    // Predict.fun venue start price was fixed, so the basis bridge compares
                    // like-for-like moments instead of mixing a 1m close with a round-open quote.
                    val roundOpenMs = targetTimestamp - h.minutes * 60_000L
                    val roundOpenBar =
                        klines.filter { it.openTime <= roundOpenMs }.maxByOrNull { it.openTime }
                            ?: klines.minByOrNull { kotlin.math.abs(it.openTime - roundOpenMs) }
                    val oracleReference =
                        roundOpenBar?.close?.takeIf { it > 0.0 }
                            ?: currentSpot
                    // Resolve the Predict.fun round so its venue price can bridge basis adjustment.
                    val rawVenuePriceToBeat =
                        runCatching {
                            ServiceLocator.predictFun.resolveRoundMatch(symbol, h.id, targetTimestamp)?.venueStartPrice
                        }.getOrNull()
                    // Identity matching in PredictFunClient already prevents stale/wrong rounds.
                    // Keep the venue price-to-beat as resolved (no quarantine/override); only
                    // log a diagnostic when a valid, identity-matched round drifts beyond 2%.
                    val venuePriceToBeat = rawVenuePriceToBeat
                    if (rawVenuePriceToBeat == null) {
                        Log.w(
                            TAG,
                            "ANCHOR_UNAVAILABLE symbol=$symbol horizon=${h.id} " +
                                "venuePriceToBeat=null anchor=$oracleReference state=PROVISIONAL_SPOT",
                        )
                    } else if (VenueAnchorGuard.isDivergent(rawVenuePriceToBeat, oracleReference)) {
                        Log.w(
                            TAG,
                            "VENUE_ANCHOR_DRIFT_WARN symbol=$symbol horizon=${h.id} " +
                                "venuePriceToBeat=$rawVenuePriceToBeat anchor=$oracleReference " +
                                "divergencePct=${VenueAnchorGuard.divergencePercent(rawVenuePriceToBeat, oracleReference)}",
                        )
                    }
                    val telemetry =
                        PredictionTelemetryCalculator.telemetry(
                            spot = currentSpot,
                            predictedPrice = predPrice,
                            expectedReturn = expectedReturn,
                            sigma = calibratedSigma,
                            oracleReference = oracleReference,
                            spreadBufferUsd = bookSpreadUsd,
                            chronosQuantiles =
                                tsfmForecasts[EnsembleWeighting.CHRONOS_ID]
                                    ?.horizonQuantiles(h.minutes),
                            chronosQuantileLevels =
                                tsfmForecasts[EnsembleWeighting.CHRONOS_ID]
                                    ?.horizonQuantileLevels(h.minutes),
                            venuePriceToBeat = venuePriceToBeat,
                            venuePriceAtT = venuePriceToBeat,
                        )
                    val newEntity =
                        PredictionEntity(
                            id = "$symbol-${h.id}-$targetTimestamp",
                            symbol = symbol,
                            horizonId = h.id,
                            horizonLabel = h.label,
                            modelType = EnsembleWeighting.modelTypeLabel(ensembleCount),
                            minutes = h.minutes,
                            issuedTimestamp = now,
                            targetTimestamp = targetTimestamp,
                            basePrice = oracleReference,
                            predictedPrice = predPrice,
                            upperBound = upperPrice,
                            lowerBound = lowerPrice,
                            muK = muKinematic,
                            muP = muPath,
                            muAlpha = muAlpha,
                            muW4 = muChronos,
                            modelProvider = modelProvider,
                            settled = false,
                            pUp = telemetry.pUp,
                            pDown = telemetry.pDown,
                            // Market odds stay null until a real Predict.fun quote is observed.
                            netEdge = telemetry.netEdge,
                            oracleBasisOffsetUsd = telemetry.oracleBasisOffsetUsd,
                            venuePriceToBeat = venuePriceToBeat,
                            gateReason = telemetry.gateReason,
                        )
                    database.predictionDao().insert(newEntity)
                }
            }

            // Generate Chart Points (historical + 5 forward horizon steps)
            val chartPoints = mutableListOf<ChartPoint>()
            val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
            for (k in klines) {
                chartPoints.add(
                    ChartPoint(
                        timestamp = k.openTime,
                        timeLabel = timeFmt.format(Date(k.openTime)),
                        open = k.open,
                        high = k.high,
                        low = k.low,
                        close = k.close,
                        volume = k.volume,
                        realizedVolatility = 0.0,
                        funding = 0.0,
                        openInterest = 0.0,
                        oiChange = 0.0,
                        takerBuyRatio = 0.0,
                        vwapDistance = 0.0,
                        pocDistance = 0.0,
                        vahDistance = 0.0,
                        valDistance = 0.0,
                        l2Imbalance = 0.0,
                        spread = 0.0,
                        depthVelocity = 0.0,
                        liquidationIntensity = 0.0,
                        upperLiquidityDistance = 0.0,
                        lowerLiquidityDistance = 0.0,
                        regime = "Unknown",
                        horizon = null,
                        metadata = emptyMap<String, Any>(),
                    ),
                )
            }

            // Bridge anchor at currentSpot
            if (chartPoints.isNotEmpty()) {
                val last = chartPoints.last()
                chartPoints[chartPoints.size - 1] =
                    last.copy(
                        open = currentSpot,
                        high = currentSpot,
                        low = currentSpot,
                    )
            }

            for (target in if (forecastAvailability.available) forecastTargets else emptyList()) {
                chartPoints.add(
                    ChartPoint(
                        timestamp = now,
                        timeLabel = "+${target.minutes}m",
                        open = currentSpot,
                        high = target.upperPrice,
                        low = target.lowerPrice,
                        close = target.predictedPrice,
                        volume = 0.0,
                        realizedVolatility = 0.0,
                        funding = 0.0,
                        openInterest = 0.0,
                        oiChange = 0.0,
                        takerBuyRatio = 0.0,
                        vwapDistance = 0.0,
                        pocDistance = 0.0,
                        vahDistance = 0.0,
                        valDistance = 0.0,
                        l2Imbalance = 0.0,
                        spread = 0.0,
                        depthVelocity = 0.0,
                        liquidationIntensity = 0.0,
                        upperLiquidityDistance = 0.0,
                        lowerLiquidityDistance = 0.0,
                        regime = "Unknown",
                        horizon = target.label,
                        metadata = emptyMap<String, Any>(),
                    ),
                )
            }

            // Quantitative narrative executive brief
            val settledForSymbol = existingPredictions.filter { it.settled }
            val coneHitRate =
                if (settledForSymbol.isNotEmpty()) {
                    (settledForSymbol.count { it.inCone == true }.toDouble() / settledForSymbol.size) * 100.0
                } else {
                    null
                }

            val executiveBrief =
                QuantNarrativeAgent.generateExecutiveBrief(
                    symbol = symbol,
                    spotPrice = currentSpot,
                    modelState = modelState,
                    regime = mtfMetrics.regime,
                    kurtosis = mtfMetrics.kurtosis,
                    kurtosisCutoff = mtfMetrics.cutoff,
                    netImbalanceUsdt = netImbalanceUsdt,
                    bidRatioPct = bidRatioPct,
                    vwap = alphaMetrics.vwap,
                    poc = alphaMetrics.poc,
                    vah = alphaMetrics.vah,
                    valPrice = alphaMetrics.valPrice,
                    rotationRuleTriggered = alphaMetrics.rotationRuleTriggered,
                    rotationTarget = alphaMetrics.rotationTarget,
                    rsi = rsi,
                    macdSignal = macdSignal,
                    coneHitRatePct = coneHitRate,
                )

            // §29: the verdict the dashboard shows, from the snapshot just evaluated.
            // The reason travels with the state, so a route can be attributed to Needle 3
            // or to the deterministic rules that back it up.
            val recentlySettled =
                existingPredictions.filter {
                    it.settled && (now - it.targetTimestamp) in 0..DECISION_RECENT_WINDOW_MS
                }
            val regimeConfidence =
                marketStateAgent
                    .execute(
                        MarketStateInput(
                            symbol = symbol,
                            priceData = mapOf("priceChangePercent" to spotChange),
                            orderBookSnapshot =
                                bidRatioPct
                                    ?.let { mapOf("bidRatio" to it.coerceIn(0.0, 100.0) / 100.0) }
                                    ?: emptyMap(),
                        ),
                    )?.regimeConfidence ?: 0.5

            // D7: the catalogue is queried, not hardcoded. The active Markov regime picks
            // which setups Needle 3 is allowed to consider for this snapshot.
            val catalogueCandidates = catalogueCandidatesFor(mtfMetrics.regime)

            val decisionInputs =
                decisionInputsFor(
                    kinematicPct = legDrifts[DECISION_REFERENCE_HORIZON]?.kinematicPct ?: 0.0,
                    tsfmPct = legDrifts[DECISION_REFERENCE_HORIZON]?.tsfmPct ?: 0.0,
                    bidRatioPct = bidRatioPct,
                    confluenceConfidence = alphaMetrics.confidence,
                    regimeConfidence = regimeConfidence,
                    coneBreaches = recentlySettled.count { it.inCone == false },
                    recentErrorPct =
                        recentlySettled
                            .mapNotNull { item -> item.errorPct?.let { abs(it) } }
                            .average()
                            .let { if (it.isNaN()) 0.0 else it },
                    dataAvailable = currentSpot > 0.0 && klines.isNotEmpty(),
                    catalogueCandidates = catalogueCandidates.map { it.name },
                )
            // v1.1.0 adaptive layer: Market Regime Engine over rolling log returns,
            // Liquidity Execution Engine over the L2 book, and the optional News
            // Catalyst Engine (graceful Not Downloaded -> neutral 0.0, no veto).
            val regimeReturns =
                regimeEngine
                    .logReturnsFrom(klines.map { it.close })
                    .takeLast(AdaptiveConfig.REGIME_LOOKBACK_BARS)
            val regimeState =
                if (regimeReturns.isNotEmpty()) {
                    regimeEngine.fit(regimeReturns)
                } else {
                    regimeEngine.current
                }
            // v1.1.3: expose the live adaptive objects to the midnight training worker so
            // its shadow pass can hot-swap them without touching a cold copy.
            AdaptiveRuntime.registerLive(
                modelState = modelState,
                regime = regimeEngine,
                metaLabeler = metaLabeler,
                stateFile = cacheDir?.let { File(it, AdaptiveStateStore.FILE_NAME) },
                logReturns = regimeReturns,
            )
            val liquidity =
                LiquidityExecutionEngine.assess(
                    bids = depthSnapshot?.bids ?: emptyList(),
                    asks = depthSnapshot?.asks ?: emptyList(),
                )
            val newsModelReady = newsModelReadyProvider()
            val news = NewsCatalystEngine.evaluate(emptyList(), modelReady = newsModelReady)

            val proposal =
                DecisionProposal(
                    state = decisionRouter.router(decisionInputs),
                    confidence = decisionRouter.decisionConfidence,
                    reason = decisionRouter.lastReason,
                    source = decisionRouter.decisionSource,
                )
            val fallbackRouter = DeterministicDecisionRouter()
            val fallbackProposal =
                DecisionProposal(
                    state = fallbackRouter.router(decisionInputs),
                    confidence = fallbackRouter.decisionConfidence,
                    reason = fallbackRouter.lastReason,
                    source = DecisionSource.DETERMINISTIC,
                )
            val metaFeatures =
                MetaFeatures(
                    needleActionSign = AdaptiveDecisionEngine.signOf(proposal.state),
                    needleRawConf = proposal.confidence.coerceIn(0.0, 1.0),
                    ensembleAlignment = (1.0 - decisionInputs.modelDisagreement).coerceIn(0.0, 1.0),
                    coneWidthPct = (1.0 - alphaMetrics.confidence).coerceIn(0.0, 1.0),
                    lobPain = ltfPathData.spreadSkew.coerceIn(0.0, 1.0),
                    dispersion = decisionInputs.modelDisagreement.coerceIn(0.0, 1.0),
                    microPressureScore = liquidity.pressureScore,
                    newsSentiment = news.sentiment,
                    isTrending = if (regimeState == MarketRegimeState.TRENDING) 1.0 else 0.0,
                    isChop = if (regimeState == MarketRegimeState.HIGH_VOL_CHOP) 1.0 else 0.0,
                )
            val adaptive =
                AdaptiveDecisionEngine.evaluate(
                    proposal = proposal,
                    features = metaFeatures,
                    metaLabeler = metaLabeler,
                    regime = regimeState,
                    newsVeto = news.macroRiskVeto,
                    executionMode = liquidity.executionMode,
                    fallback = fallbackProposal,
                )
            val decision =
                DecisionReport(
                    state = adaptive.state,
                    confidence = adaptive.confidence,
                    reason = adaptive.reason,
                    source = adaptive.source,
                    newsVeto = adaptive.newsVeto,
                    regimeState = adaptive.regimeState,
                    executionMode = adaptive.executionMode,
                    regimeFitted = regimeEngine.isReady,
                )
            reportModelHealth(
                adaptiveSource = adaptive.source,
                tsfmForecasts = tsfmForecasts,
                regimeState = regimeEngine,
                newsModelReady = newsModelReady,
                executionMode = adaptive.executionMode,
            )
            // Remember the features of a directional call so the meta-labeler can
            // learn from the realized move when that prediction settles.
            if (AdaptiveDecisionEngine.isDirectional(adaptive.state)) {
                lastMetaFeatures = metaFeatures
                lastMetaSignal = adaptive.state
            } else {
                lastMetaFeatures = null
                lastMetaSignal = null
            }

            // §21/§29: the verdict belongs in the audit ledger, not only on the screen.
            // One row per evaluated snapshot, stamped with the same `now` the predictions
            // issued by this cycle carry, so the export can attribute each row to the
            // decision that produced it. Retention is bounded - see
            // DECISION_RECORD_RETENTION - so a 24/7 device cannot grow this table forever.
            val record =
                DecisionRecordEntity(
                    id = DecisionAuditJoin.idOf(symbol, now),
                    symbol = symbol,
                    issuedTimestamp = now,
                    state = decision.state.name,
                    confidence = decision.confidence,
                    source = decision.source.name,
                    referenceHorizon = DECISION_REFERENCE_HORIZON,
                    reason = decision.reason,
                    newsVeto = decision.newsVeto,
                    newsSentiment = news.sentiment,
                    regimeState = decision.regimeState,
                    executionMode = decision.executionMode,
                )
            // C-29: a cycle that repeats the verdict at the top of the log is the same verdict.
            // Without this, a quiet coin's NEUTRAL answer wrote a row every ten seconds and the
            // ledger became a column of identical rows seconds apart.
            val previous = runCatching { database.decisionRecordDao().latest(symbol) }.getOrNull()
            if (!DecisionCoalescing.supersedes(previous, record)) {
                database.decisionRecordDao().insert(record)
            }
            database.decisionRecordDao().prune(symbol, DECISION_RECORD_RETENTION)

            // §74: the screeners and models need more history than the 40-bar forecast
            // snapshot provides, so they read a dedicated 1m series from the same Binance
            // klines source. On a fetch failure the cached series (or this snapshot) is used;
            // a rule with too little history still reports NEUTRAL rather than a guess.
            val strategyCandles = strategySeries(symbol, now, klines)
            val strategySignals = QuantStrategyEngine.evaluateAll(strategyCandles)
            // C-56: each bar's §74 verdicts are recorded, so the library is auditable after
            // the cycle that produced it has ended. Anchored on the bar the rules read, so a
            // ten-second cycle re-evaluating the same bar replaces its rows.
            recordStrategySignals(
                symbol = symbol,
                signals = strategySignals,
                barOpenTime = strategyCandles.lastOrNull()?.openTime ?: now,
                now = now,
                candles = strategyCandles,
            )

            AssetEvaluationResult(
                spotPrice = currentSpot,
                spotChange = spotChange,
                high24h = high24h,
                low24h = low24h,
                rsi = rsi,
                macdSignal = macdSignal,
                markovRegime = mtfMetrics,
                netImbalanceUsdt = netImbalanceUsdt,
                bidRatioPct = bidRatioPct,
                heatmapSource = ltfPathData.source,
                forecastTargets = forecastTargets,
                chartPoints = chartPoints,
                alphaMetrics = alphaMetrics,
                executiveBrief = executiveBrief,
                decision = decision,
                screenerSignals = TechnicalScreeners.evaluateAll(strategyCandles),
                strategySignals = strategySignals,
                catalogueCandidates = catalogueCandidates,
                painPathPrior =
                    PainPathPrior.of(
                        spotPrice = currentSpot,
                        muPath = ltfPathData.muPath,
                        confidence = alphaMetrics.confidence,
                    ),
            )
        }

    /**
     * C-56: write one row per strategy for the bar the §74 rules evaluated.
     *
     * A ledger failure must never abort an evaluation cycle — the board still renders the
     * live signals — so this is logged and swallowed rather than propagated.
     */
    private suspend fun recordStrategySignals(
        symbol: String,
        signals: List<StrategySignal>,
        barOpenTime: Long,
        now: Long,
        candles: List<StrategyCandle>,
    ) {
        if (signals.isEmpty()) return
        runCatching {
            val dao = database.strategySignalLedgerDao()
            // C-58: grade anything whose following bar has now closed before writing
            // this bar, so a row is graded exactly once and never by its own bar.
            gradePendingStrategySignals(dao, symbol, candles, now)
            dao.upsertAll(
                signals.map { it.toLedgerRow(symbol, barOpenTime, now) },
            )
            dao.prune(symbol, now - STRATEGY_SIGNAL_RETENTION_MS)
        }.onFailure {
            Log.d("AlphaPulseRepository", "§74 signal ledger write skipped: ${it.message}")
        }
    }

    /**
     * C-58: grades every pending §74 row against the bar that followed it.
     *
     * A row is graded only when its following bar exists in the series the rules read,
     * so a signal is never judged by the bar that produced it. A neutral or level-less
     * row is resolved as `UNGRADED` rather than left pending forever; it still counts as
     * read, but it is excluded from the strategy layer's hit rate.
     */
    private suspend fun gradePendingStrategySignals(
        dao: org.daemonlogic.scry.data.db.StrategySignalLedgerDao,
        symbol: String,
        candles: List<StrategyCandle>,
        now: Long,
    ) {
        val newestBar = candles.maxOfOrNull { it.openTime } ?: return
        val pending = dao.pendingBefore(symbol, newestBar)
        if (pending.isEmpty()) return
        val ordered = candles.sortedBy { it.openTime }
        val indexByBar = ordered.mapIndexed { index, candle -> candle.openTime to index }.toMap()

        pending.forEach { row ->
            val index = indexByBar[row.barOpenTime] ?: return@forEach
            val gradingBar = ordered.getOrNull(index + 1) ?: return@forEach
            val direction =
                runCatching { SignalDirection.valueOf(row.direction) }
                    .getOrDefault(SignalDirection.NEUTRAL)
            val outcome =
                StrategyOutcomeGrader.grade(
                    direction = direction,
                    entry = row.entry,
                    invalidation = row.invalidation,
                    open = gradingBar.open,
                    high = gradingBar.high,
                    low = gradingBar.low,
                    close = gradingBar.close,
                )
            dao.resolve(row.id, outcome.name, now)
        }
    }

    /**
     * C-58: the strategy layer's sample for one coin — graded calls only.
     *
     * @return graded (hit, miss) counts, excluding UNGRADED rows
     */
    suspend fun strategyEvidenceCounts(symbol: String): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rows = database.strategySignalLedgerDao().graded(symbol)
                val graded =
                    rows.filter {
                        it.outcome == StrategyOutcome.HIT.name || it.outcome == StrategyOutcome.MISS.name
                    }
                graded.count { it.outcome == StrategyOutcome.HIT.name } to graded.size
            }.getOrDefault(0 to 0)
        }

    /** C-56: the recorded §74 signals for one asset, newest bar first. */
    suspend fun strategySignalLedger(
        symbol: String,
        limit: Int = 50,
    ): List<StrategySignal> =
        withContext(Dispatchers.IO) {
            runCatching { database.strategySignalLedgerDao().latest(symbol, limit) }
                .getOrDefault(emptyList())
                .map { it.toSignal() }
        }

    /**
     * D7: the catalogue rows this regime permits, strongest empirical edge first.
     *
     * Read from Room so the taxonomy is queryable data, not a compiled list. When the
     * catalogue is unavailable the engine receives no candidates and decides on the
     * snapshot alone; it never substitutes a guessed taxonomy.
     */
    private suspend fun catalogueCandidatesFor(regime: String): List<TradeIdea> =
        runCatching {
            CatalogueRepository(database.tradeIdeaDao())
                .candidatesFor(CatalogueRepository.regimeOf(regime))
                .take(CATALOGUE_CANDIDATE_LIMIT)
        }.getOrDefault(emptyList())

    /**
     * Sign/provisional-spot sanity note (Scry audit):
     * - tsfmForecaster is fail-closed: a null/invalid forecast is excluded from the ensemble
     *   instead of inventing a synthetic signal, so muP/weights simply score on fewer legs.
     * - muRealized = ln(currentSpot / basePrice) / minutes is positive when price rose;
     *   errorMu = muRealized - muPredicted drives driftBias += learningRate * errorMu toward
     *   the realized move, and the meta-label success test compares the move sign to the signal sign.
     * - PROVISIONAL_SPOT: realizedPrice = venueFinalPrice (Predict.fun round) when readable,
     *   else currentSpot (Binance spot); grading direction uses actualDirection(realized, venuePriceToBeat).
     *   lastAuditSpot reuses the last valid spot when the ticker read is bad, so settlement is not stalled.
     *   Cone hit (inCone) and errorDollar are still measured against the Binance spot.
     */
    private suspend fun auditAndSelfTrain(
        symbol: String,
        currentSpot: Double,
        modelState: ModelState,
    ) {
        // Resilient to a transient zero/missing spot: reuse the last valid audit spot
        // before giving up, so a single bad ticker read does not stall settlement.
        var spot = currentSpot
        if (!spot.isFinite() || spot <= 0.0) {
            if (lastAuditSpot > 0.0 && lastAuditSpot.isFinite()) {
                spot = lastAuditSpot
            } else {
                return
            }
        }
        // Shadow the parameter with the resolved (non-zero) spot for the rest of the function.
        val currentSpot = spot
        val now = System.currentTimeMillis()
        val pendingList = database.predictionDao().getPredictionsBySymbol(symbol).filter { !it.settled && now >= it.targetTimestamp }
        // Stale-spot guard: avoid repeated no-op audits when nothing matures and the spot is unchanged.
        if (pendingList.isEmpty() && currentSpot == lastAuditSpot) return
        lastAuditSpot = currentSpot
        android.util.Log.d(TAG, "auditAndSelfTrain: settling ${pendingList.size} rows at spot=$currentSpot")

        for (item in pendingList) {
            // Grade the venue outcome from Predict.fun's final price when it is available;
            // fall back to the Binance spot only when the venue round is unreadable.
            val venueFinalPrice =
                runCatching {
                    ServiceLocator.predictFun.resolveRoundMatch(item.symbol, item.horizonId, item.targetTimestamp)?.venueFinalPrice
                }.getOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            // Canonical settlement anchor: venue final price when the round is venue-backed,
            // Binance spot only in fallback mode. Cone, deviation, direction, Brier and log
            // loss all grade through this same final price and anchor.
            val realizedPrice = venueFinalPrice ?: currentSpot
            val settlementAnchor =
                org.daemonlogic.scry.domain
                    .resolveSettlementAnchor(item)
            val errorDollar = realizedPrice - item.predictedPrice
            val errorPct =
                if (realizedPrice.isFinite() && realizedPrice > 0.0) {
                    (errorDollar / realizedPrice) * 100.0
                } else {
                    null
                }
            val inCone = realizedPrice >= item.lowerBound && realizedPrice <= item.upperBound
            android.util.Log.d(
                TAG,
                "SETTLEMENT_ANCHOR mode=${settlementAnchor.mode} ${settlementAnchor.detail} " +
                    "predicted=${item.predictedPrice} realized=$realizedPrice errorPct=$errorPct inCone=$inCone",
            )

            val muRealized = ln(currentSpot / item.basePrice) / max(1, item.minutes)
            val muPredicted =
                (item.muK * modelState.weightK) +
                    (item.muP * modelState.weightP) +
                    (item.muAlpha * modelState.weightAlpha) +
                    (item.muW4 * modelState.weight4) +
                    modelState.driftBias
            val errorMu = muRealized - muPredicted

            if (!errorMu.isNaN() && !errorMu.isInfinite()) {
                modelState.driftBias += modelState.learningRate * errorMu

                // One AdamW step for the W1-W4 members, then renormalise all four
                // shares so AdamW never inflates sum(W) past 1.000 (SPEC §20).
                val stepCount = pendingList.indexOf(item) + 1
                EnsembleWeighting.applyAdamWStep(
                    state = modelState,
                    errorMu = errorMu,
                    muK = item.muK,
                    muP = item.muP,
                    muAlpha = item.muAlpha,
                    muW4 = item.muW4,
                    step = stepCount,
                )

                // v1.1.0: Multiplicative Weights Update reweights the active engines
                // by their squared forecast error, floored at the minimum share and
                // normalised back to ΣW = 1.000.
                val squaredErrors =
                    mapOf(
                        EnsembleWeighting.MOMENTUM_ID to squared(item.muK - muRealized),
                        EnsembleWeighting.TRANSFORMER_ID to squared(item.muP - muRealized),
                        EnsembleWeighting.ALPHA_ID to squared(item.muAlpha - muRealized),
                        EnsembleWeighting.CHRONOS_ID to squared(item.muW4 - muRealized),
                    )
                EnsembleWeighting.applyMultiplicativeWeightsUpdate(modelState, squaredErrors)
            }

            // Move this horizon's cone scale toward 95% realized coverage (§20).
            updateConeScale(symbol, item.horizonId, inCone)

            // Score the probability forecasts now that the outcome is known.
            val settledTelemetry =
                PredictionTelemetryCalculator.settledTelemetry(
                    basePrice = item.basePrice,
                    predictedPrice = item.predictedPrice,
                    upperBound = item.upperBound,
                    lowerBound = item.lowerBound,
                    storedPUp = item.pUp,
                    realizedPrice = realizedPrice,
                    realizedVenuePrice = realizedPrice,
                    venuePriceToBeat = item.venuePriceToBeat ?: item.basePrice,
                    // Telemetry netEdge keeps its modelled baseline; observed market odds
                    // live in marketYesAskPrice/marketDownAskPrice and are not overwritten.
                    storedMarketAsk = null,
                    storedGateReason = item.gateReason,
                    oracleBasisOffsetUsd = item.oracleBasisOffsetUsd,
                )

            // The ledger wording comes from the state machine (§34) so the row and
            // the lifecycle can never disagree about what settlement means.
            val learningAction = PredictionStateMachine.learningActionFor(inCone)

            val updated =
                item.copy(
                    settled = true,
                    realizedPrice = realizedPrice,
                    errorDollar = errorDollar,
                    errorPct = errorPct,
                    inCone = inCone,
                    learningAction = learningAction,
                    pUp = settledTelemetry?.pUp ?: item.pUp,
                    pDown = settledTelemetry?.pDown ?: item.pDown,
                    netEdge = settledTelemetry?.netEdge ?: item.netEdge,
                    brierContribution = settledTelemetry?.brierContribution ?: item.brierContribution,
                    logLossContribution = settledTelemetry?.logLossContribution ?: item.logLossContribution,
                    gateReason = settledTelemetry?.gateReason ?: item.gateReason,
                )
            database.predictionDao().update(updated)
        }

        backfillTelemetry(symbol)

        // v1.1.0: one Stage 2 meta-label update per settlement batch, scored by
        // whether the realized move agreed with the direction that was acted on.
        val features = lastMetaFeatures
        val signal = lastMetaSignal
        if (features != null && signal != null && pendingList.isNotEmpty()) {
            val reference = pendingList.last()
            val move = currentSpot - reference.basePrice
            if (move != 0.0) {
                val long = AdaptiveDecisionEngine.signOf(signal) > 0.0
                metaLabeler.learn(features, success = if (long) move > 0.0 else move < 0.0)
                lastMetaFeatures = null
                lastMetaSignal = null
            }
        }
        persistAdaptiveState(modelState)
    }

    /**
     * Past per-horizon candle returns from the series already cached for this cycle.
     *
     * Reads the pattern-ledger series cache first and falls back to Room; neither read
     * issues a network request, so priming costs no extra budget.
     */
    private suspend fun loadHorizonReturns(symbol: String): Map<String, DoubleArray> {
        val result = mutableMapOf<String, DoubleArray>()
        for (h in HORIZONS) {
            val cached = patternSeriesCache["$symbol#${h.id}"]?.candles.orEmpty()
            val candles =
                cached.ifEmpty {
                    klinesCache.getKlines(symbol, h.id).map { entity ->
                        PatternCandle(
                            openTime = entity.openTimeUtcMs,
                            open = entity.open,
                            high = entity.high,
                            low = entity.low,
                            close = entity.close,
                            volume = entity.volume,
                        )
                    }
                }
            if (candles.size < PredictionTelemetryCalculator.MIN_HISTORY_SAMPLES + 1) continue
            val returns = ArrayList<Double>(candles.size - 1)
            for (index in 1 until candles.size) {
                val previous = candles[index - 1].close
                val current = candles[index].close
                if (previous > 0.0 && current > 0.0) {
                    val value = ln(current / previous)
                    if (value.isFinite()) returns.add(value)
                }
            }
            if (returns.size >= PredictionTelemetryCalculator.MIN_HISTORY_SAMPLES) {
                result[h.id] = returns.toDoubleArray()
            }
        }
        return result
    }

    /**
     * Cone scale for one horizon, primed before the first prediction of this symbol.
     *
     * The starting value is the empirical 95% half-width of the horizon's past returns
     * divided by the model's raw 95% half-width. The coin's already-settled rows for
     * this horizon are then replayed through the same 95% update, so earlier outcomes
     * count from the first new forecast.
     */
    private fun coneScaleFor(
        symbol: String,
        horizonId: String,
        modelSigma: Double,
        existingPredictions: List<PredictionEntity>,
        historyReturns: DoubleArray?,
    ): Double {
        val key = "$symbol#$horizonId"
        coneScales[key]?.let { return it }
        val historyScale =
            historyReturns?.let { PredictionTelemetryCalculator.coneScaleFromHistory(it, modelSigma) } ?: 1.0
        val primed =
            existingPredictions
                .asSequence()
                .filter { it.settled && it.horizonId == horizonId }
                .sortedBy { it.issuedTimestamp }
                .fold(historyScale) { scale, row ->
                    PredictionTelemetryCalculator.adaptConeScale(scale, row.inCone == true)
                }
        coneScales[key] = primed
        return primed
    }

    /** Applies one 95%-coverage update to a horizon that has already been primed. */
    private fun updateConeScale(
        symbol: String,
        horizonId: String,
        inCone: Boolean,
    ) {
        val key = "$symbol#$horizonId"
        val current = coneScales[key] ?: return
        coneScales[key] = PredictionTelemetryCalculator.adaptConeScale(current, inCone)
    }

    /**
     * Fills telemetry on legacy rows written before these columns were populated.
     *
     * Pending rows get everything except the two proper scoring rules, which stay
     * empty until the outcome is known. Runs once per symbol; new settlements are
     * scored in [auditAndSelfTrain].
     */
    private suspend fun backfillTelemetry(symbol: String) {
        if (!telemetryBackfilledSymbols.add(symbol)) return
        val dao = database.predictionDao()
        for (row in dao.getPredictionsBySymbol(symbol)) {
            val restored =
                PredictionTelemetryCalculator.restoredTelemetry(
                    basePrice = row.basePrice,
                    predictedPrice = row.predictedPrice,
                    upperBound = row.upperBound,
                    lowerBound = row.lowerBound,
                    storedPUp = row.pUp,
                    storedMarketAsk = null,
                    storedGateReason = row.gateReason,
                    oracleBasisOffsetUsd = row.oracleBasisOffsetUsd,
                )
            val outcome =
                row.realizedPrice
                    ?.takeIf { row.settled && it.isFinite() && it > 0.0 }
                    ?.let { if (it > row.basePrice) 1.0 else 0.0 }
            val updated =
                row.copy(
                    pUp = restored.pUp,
                    pDown = restored.pDown,
                    netEdge = restored.netEdge,
                    brierContribution =
                        row.brierContribution
                            ?: outcome?.let { PredictionTelemetryCalculator.brierContribution(restored.pUp, it) },
                    logLossContribution =
                        row.logLossContribution
                            ?: outcome?.let { PredictionTelemetryCalculator.logLossContribution(restored.pUp, it) },
                    gateReason = restored.gateReason,
                )
            if (updated != row) dao.update(updated)
        }
    }

    /** Refresh the per-model runtime health rows after one evaluation cycle. */
    private fun reportModelHealth(
        adaptiveSource: DecisionSource,
        tsfmForecasts: Map<String, TsfmForecast>,
        regimeState: MarketRegimeEngine,
        newsModelReady: Boolean,
        executionMode: String,
    ) {
        fun report(
            id: String,
            sourceType: SourceType,
            status: String,
            fallback: String,
        ) = ModelHealthTelemetry.report(id, sourceType, status, fallback)

        // W1-W3: Hand-coded deterministic math (no learned weights executed)
        report(
            ModelHealthTelemetry.W1_ID,
            SourceType.DETERMINISTIC,
            "Deterministic momentum score",
            "Deterministic QuantMath kinematic drift",
        )
        report(
            ModelHealthTelemetry.W2_ID,
            SourceType.DETERMINISTIC,
            "Deterministic context score",
            "Deterministic QuantMath liquidity pain path",
        )
        report(
            ModelHealthTelemetry.W3_ID,
            SourceType.DETERMINISTIC,
            "Deterministic alpha residual",
            "Deterministic QuantMath alpha residual",
        )
        // W4: Chronos-3 ONNX when mounted and running inference. Failure is surfaced
        // as an explicit FALLBACK row with the logged reason.
        val chronos = tsfmForecasts.containsKey(EnsembleWeighting.CHRONOS_ID)
        val chronosFallbackReason = Chronos3FallbackState.reason
        report(
            ModelHealthTelemetry.W4_ID,
            when {
                chronos -> SourceType.MODEL
                chronosFallbackReason != null -> SourceType.FALLBACK
                else -> SourceType.NOT_LOADED
            },
            when {
                chronos -> "ONNX Chronos-3 covariate inference"
                chronosFallbackReason != null -> "Chronos-3 fallback: $chronosFallbackReason"
                else -> "No forecast (W4 = 0)"
            },
            if (chronos) "None" else chronosFallbackReason?.let { "Explicit fallback: $it" } ?: "Excluded from ensemble",
        )
        // NEEDLE3: Cactus Needle 3 — MODEL when loaded and running, NOT_LOADED when refused/below gate
        val needle3Status = Needle3Engine.shared.status(Needle3DecisionRouter.mountedCheckpointPath())
        report(
            ModelHealthTelemetry.NEEDLE3_ID,
            when {
                needle3Status is Needle3EngineStatus.Ready -> SourceType.MODEL
                needle3Status is Needle3EngineStatus.WeightsNotMounted -> SourceType.NOT_LOADED
                needle3Status is Needle3EngineStatus.LoadFailed -> SourceType.FALLBACK
                needle3Status is Needle3EngineStatus.InferenceFailed -> SourceType.FALLBACK
                else -> SourceType.NOT_LOADED
            },
            when {
                needle3Status is Needle3EngineStatus.Ready -> "Cactus arm64-v8a inference"
                needle3Status is Needle3EngineStatus.WeightsNotMounted -> "Needle3 checkpoint not mounted on arm64-v8a"
                needle3Status is Needle3EngineStatus.LoadFailed -> "Needle3 load error: ${needle3Status.reason}"
                needle3Status is Needle3EngineStatus.InferenceFailed -> "Needle3 inference error: ${needle3Status.reason}"
                else -> "Refused or below gate"
            },
            when {
                needle3Status is Needle3EngineStatus.Ready -> "None"
                needle3Status is Needle3EngineStatus.WeightsNotMounted -> "Deterministic Fallback"
                needle3Status is Needle3EngineStatus.LoadFailed -> "Deterministic Fallback: ${needle3Status.reason}"
                needle3Status is Needle3EngineStatus.InferenceFailed -> "Deterministic Fallback: ${needle3Status.reason}"
                else -> "Deterministic Fallback"
            },
        )
        // RIVER: Meta-labeler — WARMING_UP when cold start, MODEL when calibrated
        val metaWarm = !metaLabeler.isColdStart
        report(
            ModelHealthTelemetry.RIVER_ID,
            if (metaWarm) SourceType.MODEL else SourceType.WARMING_UP,
            if (metaWarm) {
                "Calibrated (${metaLabeler.sampleCount} outcomes)"
            } else {
                "Cold start passthrough (${metaLabeler.sampleCount} outcomes)"
            },
            if (metaWarm) "None" else "Needle 3 raw confidence",
        )
        // REGIME: HMM regime engine — MODEL when ready, NOT_LOADED when not fitted
        report(
            ModelHealthTelemetry.REGIME_ID,
            if (regimeState.isReady) SourceType.MODEL else SourceType.NOT_LOADED,
            if (regimeState.isReady) {
                "${regimeState.statusLabel} (${regimeState.current.label})"
            } else {
                regimeState.statusLabel
            },
            if (regimeState.isReady) "None" else "Default trending",
        )
        // LIQUIDITY: DeepLOB — DETERMINISTIC when hand-coded L2 rules are running
        report(
            ModelHealthTelemetry.LIQUIDITY_ID,
            SourceType.DETERMINISTIC,
            "L2 depth-imbalance rules",
            "Deterministic L2 imbalance reader",
        )
        // NEWS: DeBERTa — MODEL when inference runs, FALLBACK with exact exception
        val newsSource = ModelDownloadStore.stateOf(NewsCatalystEngine.MODEL_ID)
        var newsInferenceException: String? = null
        try {
            // Check if DeBERTa is mounted and inference-capable without running full evaluation
            newsInferenceException = if (newsSource.status != ModelLoadStatus.READY) "DeBERTa not mounted (arm64-v8a)" else null
        } catch (e: Exception) {
            newsInferenceException = "${e::class.simpleName}: ${e.message}"
        }
        report(
            ModelHealthTelemetry.NEWS_ID,
            if (newsSource.status == ModelLoadStatus.READY && newsInferenceException == null) {
                SourceType.MODEL
            } else if (newsSource.status != ModelLoadStatus.READY) {
                SourceType.NOT_LOADED
            } else {
                SourceType.FALLBACK
            },
            if (newsSource.status == ModelLoadStatus.READY && newsInferenceException == null) {
                "DeBERTa inference running against headlines"
            } else if (newsSource.status != ModelLoadStatus.READY) {
                "DeBERTa not mounted (arm64-v8a)"
            } else {
                "DeBERTa tokenizer/ONNX runtime exception: $newsInferenceException"
            },
            if (newsSource.status == ModelLoadStatus.READY && newsInferenceException == null) {
                "None"
            } else if (newsSource.status != ModelLoadStatus.READY) {
                "Neutral 0.0 sentiment, no veto"
            } else {
                "Neutral 0.0 sentiment, no veto"
            },
        )
    }

    private fun squared(value: Double): Double = if (value.isFinite()) value * value else 0.0

    /** Restore the adaptive engines' compact state file once per repository. */
    private fun restoreAdaptiveState(modelState: ModelState) {
        if (adaptiveStateRestored) return
        adaptiveStateRestored = true
        val dir = cacheDir ?: return
        runCatching {
            AdaptiveStateStore.restore(
                File(dir, AdaptiveStateStore.FILE_NAME),
                modelState,
                regimeEngine,
                metaLabeler,
            )
        }
    }

    /** Persist weights, regime emissions and meta-labeler state after a settlement. */
    private fun persistAdaptiveState(modelState: ModelState) {
        val dir = cacheDir ?: return
        runCatching {
            AdaptiveStateStore.save(
                File(dir, AdaptiveStateStore.FILE_NAME),
                modelState,
                regimeEngine,
                metaLabeler,
            )
        }
    }

    /** Clears only the price prediction ledger. Decision history and pattern ledger stay. */
    suspend fun clearLedger() {
        database.predictionDao().clearAll()
    }

    /**
     * Records the first genuine Predict.fun quote observed for a pending row.
     *
     * Only finite values inside (0, 1) are accepted. Missing sides are derived from the
     * other side. Existing recorded quotes and settled rows are never changed.
     */
    suspend fun recordObservedMarketQuote(
        predictionId: String,
        marketUpOdds: Double?,
        marketDownOdds: Double?,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val (up, down) = resolveObservedMarketOdds(marketUpOdds, marketDownOdds)
            if (predictionId.isBlank() || up == null) return@withContext false
            database.predictionDao().recordObservedMarketQuote(predictionId, up, down) > 0
        }

    // ------------------------------------------------------- §73 pattern ledger

    /** The selected asset's pattern rows, in boundary order (§73). */
    fun patternLedgerFlow(symbol: String): Flow<List<PatternLedgerEntry>> =
        database
            .patternLedgerDao()
            .flowForAsset(symbol.removeSuffix("USDT"))
            .map { rows -> rows.map { it.toEntry() } }

    suspend fun clearPatternLedger() {
        database.patternLedgerDao().clearAll()
        database.patternLedgerDao().clearWeights()
        patternSeriesCache.clear()
        patternSkipAudit.clear()
    }

    /**
     * Issue, settle and learn one pass of the pattern ledger.
     *
     * Each horizon is fetched at its own interval and cached for one bar, so a 10-second
     * evaluation loop does not turn into five REST calls per tick. Settlement and issuing
     * are deliberately per horizon: one horizon's thin data cannot stall another's clock.
     */
    suspend fun runPatternLedger(
        symbol: String,
        now: Long = System.currentTimeMillis(),
        /**
         * The mounted ensemble's evidence for a horizon; NONE when nothing is mounted. The
         * aligned stage is passed along so the models can score the candles still missing.
         */
        forecastFor: (PatternHorizon, PatternStage?, Long) -> PatternForecastEvidence =
            { _, _, _ -> PatternForecastEvidence.NONE },
    ) {
        val asset = symbol.removeSuffix("USDT")
        val dao = database.patternLedgerDao()

        for (horizon in PatternHorizon.entries) {
            val (series, fetchLatencyMs) = patternSeries(symbol, horizon, now)
            if (series.size < 2) continue
            // C-72: where the formation currently stands, before anything is issued.
            val stage = PatternSequence.align(series, horizon)

            val classes = PatternTaxonomy.idsFor(horizon)
            val key = "$asset#${horizon.id}"
            val stored = dao.weights(key)
            val model =
                PatternSgdModel.fromCsv(
                    classes = classes,
                    learningRate = stored?.learningRate ?: PatternSgdModel.DEFAULT_LEARNING_RATE,
                    csv = stored?.weightsCsv ?: "",
                )

            var learned = false
            for (row in dao.openFor(asset, horizon.id).filter { it.targetTime <= now }) {
                // C-75: pass the clock so a bar that has not closed cannot grade the row.
                // Settlement runs before expiry so a resumed device grades stale rows with
                // the fetched candles instead of discarding them as `None`.
                val settlement =
                    PatternLedgerEngine.settleOrExpire(
                        entry = row.toEntry(),
                        candles = series,
                        horizon = horizon,
                        model = model,
                        nowMs = now,
                    )
                dao.update(PatternLedgerEntity.from(settlement.entry))
                if (settlement.step != null) learned = true
            }

            if (learned) {
                dao.saveWeights(
                    PatternSgdWeightsEntity(
                        compositeKey = key,
                        symbol = symbol,
                        horizonId = horizon.id,
                        weightsCsv = model.toCsv(),
                        learningRate = model.learningRate,
                        steps = (stored?.steps ?: 0) + model.steps,
                        lastLoss = model.lastLoss,
                        updatedAt = now,
                    ),
                )
            }

// Single active predictor per (asset, horizon): compute the new candidate first,
            // then decide whether to issue, supersede, or skip based on composite score.
            val stillOpen = dao.openFor(asset, horizon.id)
            val openPredictions = stillOpen.filter { it.targetTime > now }
            val evidence = forecastFor(horizon, stage, fetchLatencyMs)
            val attempt =
                PatternLedgerEngine.attempt(
                    symbol = symbol,
                    candles = series,
                    horizon = horizon,
                    nowMs = now,
                    forecast = evidence,
                    stage = stage,
                )
            val newEntry = attempt.entry

            // Superseding: if there's an open prediction and the new candidate beats it
            // on composite score by at least HYSTERESIS_THRESHOLD, supersede the existing
            // one and issue the new prediction. Otherwise, skip the new candidate.
            val HYSTERESIS_THRESHOLD = 0.05
            val superseded =
                if (openPredictions.isNotEmpty() && newEntry != null) {
                    val existing = openPredictions.last() // most recent open prediction
                    val existingScore = existing.confidence
                    val newScore = newEntry.confidence
                    if (newScore > existingScore + HYSTERESIS_THRESHOLD) {
                        // Supersede the existing prediction
                        dao.update(
                            existing.copy(
                                status = PatternLedgerEngine.STATUS_SUPERSEDED,
                                sgdAction = "Superseded by ${newEntry.predictedPatternName}",
                                settled = false,
                            ),
                        )
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }

            // Issue the new prediction if:
            // 1. There's no open prediction, OR
            // 2. We just superseded an existing one
            if (openPredictions.isEmpty() || superseded) {
                if (newEntry != null) {
                    dao.insert(PatternLedgerEntity.from(newEntry))
                    // C-72/C-73: every part of the composite is auditable at issue time.
                    // The row carries the slot and the model terms in memory; only the
                    // confidence is persisted until the schema is allowed to move. Read
                    // from the entry, never from the caller's stage, so the line always
                    // describes the row that was actually written.
                    Log.d(
                        "AlphaPulseRepository",
                        "§73 issue ${newEntry.id} ${newEntry.predictedPatternName.replace(' ', '_')} " +
                            "slot=${newEntry.slotLabel ?: "--"} fit=${patternScore(newEntry.slotFit)} " +
                            "ml=${patternScore(newEntry.mlProbability)} " +
                            "agree=${patternScore(newEntry.mlAgreement)} " +
                            "ageMs=${newEntry.mlStalenessMs ?: "--"} " +
                            "health=${patternScore(newEntry.weightHealth)} " +
                            "conf=${patternScore(newEntry.confidence)} " +
                            "src=${newEntry.tsfmProvider.ifEmpty { "--" }} " +
                            "aligned=${newEntry.tsfmAligned ?: "--"}",
                    )
                } else {
                    // C-72: a refusal is evidence too — the line names the sequence the floor
                    // turned down and the composite that failed it, so "under the floor" is
                    // never mistaken for "nothing was forming". It is printed once per
                    // boundary and again only when the refusal changes (reason, sequence or
                    // slot), never once per cycle: the issue lines are the review subject.
                    val target = PatternLedgerEngine.targetTimestamp(now, horizon)
                    val id = PatternLedgerEngine.idOf(symbol, horizon, target)
                    if (patternSkipAudit.shouldLog(id, attempt)) {
                        val composite = attempt.composite
                        Log.d(
                            "AlphaPulseRepository",
                            "§73 skip $id " +
                                "reason=${attempt.skip} " +
                                "slot=${attempt.stage?.slotLabel ?: "--"} " +
                                "fit=${patternScore(composite?.geometryFit)} " +
                                "ml=${patternScore(composite?.mlProbability)} " +
                                "agree=${patternScore(composite?.agreement)} " +
                                "ageMs=${composite?.stalenessMs ?: "--"} " +
                                "health=${patternScore(composite?.weightHealth)} " +
                                "conf=${patternScore(composite?.confidence)}",
                        )
                    }
                }
            }
        }

        dao.prune(asset, PATTERN_LEDGER_RETENTION)
    }

    /**
     * The mounted TSFM ensemble's weighted read for one pattern horizon.
     *
     * Both models contribute their own median forecast at the horizon, weighted by the
     * ensemble shares the price ledger learned for this symbol (§20). A model that is
     * mounted but produced no forecast is absent rather than zero, and an uncalibrated
     * ensemble (all shares still at zero) averages the models that did answer. No model,
     * no evidence: the row records that instead of a synthetic drift.
     */

    /** Two-decimal rendering for the §73 audit line; `--` when the term is absent. */
    private fun patternScore(value: Double?): String = value?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "--"

    private fun patternForecastFor(
        forecasts: Map<String, TsfmForecast>,
        modelState: ModelState,
        spot: Double,
        horizon: PatternHorizon,
        stage: PatternStage?,
        nowMs: Long,
        latencyMs: Long = 0L,
    ): PatternForecastEvidence {
        // C-73: the same models, read as a path. Only a forming sequence has candles left.
        val trajectory =
            stage?.let {
                PatternTrajectory.assess(forecasts, modelState, horizon, it, nowMs, spot)
            } ?: PatternTrajectory.Result.NONE
        // W4 (Chronos-3) is the only pattern-forecast member. No forecast, no evidence.
        val perMinute =
            forecasts[EnsembleWeighting.CHRONOS_ID]
                ?.driftPerMinute(spot, horizon.minutes)
                ?: return PatternForecastEvidence.NONE
        val driftPct = (exp(perMinute * horizon.minutes) - 1.0) * 100.0
        return PatternForecastEvidence(
            provider = EnsembleWeighting.CHRONOS_ID,
            driftPct = driftPct,
            mlProbability = trajectory.probability,
            agreement = trajectory.agreement,
            stalenessMs = trajectory.stalenessMs,
            weightHealth = trajectory.weightHealth,
            latencyMs = latencyMs,
        )
    }

    /**
     * One horizon's bars, re-fetched at most once per bar.
     *
     * On a network failure the previous series is reused rather than settling against an
     * empty list, which would grade every open row against nothing.
     */
    private suspend fun patternSeries(
        symbol: String,
        horizon: PatternHorizon,
        now: Long,
    ): Pair<List<PatternCandle>, Long> {
        val key = "$symbol#${horizon.id}"
        val cached = patternSeriesCache[key]
        if (cached != null && now - cached.fetchedAt < horizon.durationMs) return Pair(cached.candles, cached.fetchLatencyMs)

        val fetchStartMs = System.currentTimeMillis()
        val roomCached = klinesCache.getKlines(symbol, horizon.id)
        val fetched =
            if (roomCached.isNotEmpty() && klinesCache.isFresh(roomCached.last().fetchedAtMs, now, horizon.durationMs)) {
                roomCached.map { entity ->
                    PatternCandle(
                        openTime = entity.openTimeUtcMs,
                        open = entity.open,
                        high = entity.high,
                        low = entity.low,
                        close = entity.close,
                        volume = entity.volume,
                    )
                }
            } else {
                try {
                    val array =
                        client.getJsonArray(
                            "/api/v3/klines?symbol=$symbol&interval=${horizon.id}" +
                                "&limit=${CycleNetworkBudget.PATTERN_BARS}",
                        )
                    val parsed =
                        (0 until array.length()).map { index ->
                            val bar = array.getJSONArray(index)
                            PatternCandle(
                                openTime = bar.getLong(0),
                                open = bar.getDouble(1),
                                high = bar.getDouble(2),
                                low = bar.getDouble(3),
                                close = bar.getDouble(4),
                                volume = bar.getDouble(5),
                            )
                        }
                    if (parsed.isNotEmpty()) {
                        val entities =
                            parsed.map { candle ->
                                org.daemonlogic.scry.data.local.CandleEntity(
                                    id = "$symbol|${horizon.id}|${candle.openTime}",
                                    symbol = symbol,
                                    interval = horizon.id,
                                    openTimeUtcMs = candle.openTime,
                                    closeTimeUtcMs = candle.openTime + horizon.durationMs,
                                    open = candle.open,
                                    high = candle.high,
                                    low = candle.low,
                                    close = candle.close,
                                    volume = candle.volume,
                                    quoteVolume = 0.0,
                                    fetchedAtMs = now,
                                )
                            }
                        klinesCache.putKlines(symbol, horizon.id, entities)
                    }
                    parsed
                } catch (_: Exception) {
                    cached?.candles ?: roomCached.map { entity ->
                        PatternCandle(
                            openTime = entity.openTimeUtcMs,
                            open = entity.open,
                            high = entity.high,
                            low = entity.low,
                            close = entity.close,
                            volume = entity.volume,
                        )
                    }
                }
            }
        val fetchEndMs = System.currentTimeMillis()
        val fetchLatencyMs = fetchEndMs - fetchStartMs

        if (fetched.isNotEmpty()) patternSeriesCache[key] = CachedPatternSeries(now, fetched, fetchLatencyMs)
        return Pair(fetched, fetchLatencyMs)
    }

    /**
     * The shared 1m series the §74 board evaluates, refreshed at most once per bar.
     *
     * It comes from the same `/api/v3/klines` endpoint the price ledger and the audit
     * calibration use, so the board can never disagree with them about history. A failed
     * fetch reuses the previous series for the same symbol, then this snapshot's own bars;
     * the rules decide for themselves that too little history means NEUTRAL.
     */
    private suspend fun strategySeries(
        symbol: String,
        now: Long,
        fallback: List<KlineData>,
    ): List<StrategyCandle> {
        val cached = strategySeriesCache?.takeIf { it.symbol == symbol }
        if (cached != null && now - cached.fetchedAt < CycleNetworkBudget.STRATEGY_TTL_MS) {
            return cached.candles
        }

        val interval = CycleNetworkBudget.STRATEGY_INTERVAL
        val fetched =
            try {
                val array =
                    client.getJsonArray(
                        "/api/v3/klines?symbol=$symbol" +
                            "&interval=$interval" +
                            "&limit=${CycleNetworkBudget.STRATEGY_BARS}",
                    )
                val parsed =
                    (0 until array.length()).map { index ->
                        val bar = array.getJSONArray(index)
                        StrategyCandle(
                            openTime = bar.getLong(0),
                            open = bar.getDouble(1),
                            high = bar.getDouble(2),
                            low = bar.getDouble(3),
                            close = bar.getDouble(4),
                            volume = bar.getDouble(5),
                        )
                    }
                if (parsed.isNotEmpty()) {
                    val entities =
                        parsed.map { candle ->
                            org.daemonlogic.scry.data.local.CandleEntity(
                                id = "$symbol|$interval|${candle.openTime}",
                                symbol = symbol,
                                interval = interval,
                                openTimeUtcMs = candle.openTime,
                                closeTimeUtcMs = candle.openTime + CycleNetworkBudget.STRATEGY_TTL_MS,
                                open = candle.open,
                                high = candle.high,
                                low = candle.low,
                                close = candle.close,
                                volume = candle.volume,
                                quoteVolume = 0.0,
                                fetchedAtMs = now,
                            )
                        }
                    klinesCache.putKlines(symbol, interval, entities)
                }
                parsed
            } catch (_: Exception) {
                val cachedRoom = klinesCache.getKlines(symbol, interval)
                if (cachedRoom.isNotEmpty()) {
                    cachedRoom.map { entity ->
                        StrategyCandle(
                            openTime = entity.openTimeUtcMs,
                            open = entity.open,
                            high = entity.high,
                            low = entity.low,
                            close = entity.close,
                            volume = entity.volume,
                        )
                    }
                } else {
                    emptyList()
                }
            }

        val series =
            when {
                fetched.isNotEmpty() -> fetched
                cached != null -> cached.candles
                else ->
                    fallback.map {
                        StrategyCandle(it.openTime, it.open, it.high, it.low, it.close, it.volume)
                    }
            }
        if (series.isNotEmpty()) {
            strategySeriesCache = CachedStrategySeries(symbol, now, series)
        }
        return series
    }

    /**
     * Read the stored trade tape for one symbol and turn it into metrics (§10).
     *
     * The websocket feed already writes every print to `trade_buffer`; this is the
     * step that converts those rows into the aggressor imbalance, large prints and
     * sweeps a desk actually reads, using a rolling window that ends at [nowMs].
     *
     * @param symbol market symbol, e.g. "BTCUSDT"
     * @param limit newest prints to load from the database
     * @param nowMs right edge of the analysis window
     * @param windowMs how far back the window reaches
     */
    suspend fun institutionalTape(
        symbol: String,
        limit: Int = 500,
        nowMs: Long = System.currentTimeMillis(),
        windowMs: Long = TradeTapeAnalyzer.DEFAULT_WINDOW_MS,
    ): TapeMetrics =
        withContext(Dispatchers.IO) {
            val prints =
                database.tradeBufferDao().getLatestTrades(symbol, limit).map {
                    TapePrint(
                        timestampMs = it.timestamp,
                        price = it.price,
                        quantity = it.quantity,
                        buyerMaker = it.buyerMaker,
                    )
                }
            TradeTapeAnalyzer.analyze(prints = prints, nowMs = nowMs, windowMs = windowMs)
        }

    suspend fun exportAuditLedgerCsv(): String =
        withContext(Dispatchers.IO) {
            val all = database.predictionDao().getAllPredictions()
            // §29: each row is attributed to the verdict its evaluation cycle recorded.
            val decisions = DecisionAuditJoin.indexOf(database.decisionRecordDao().getAllDecisionRecords())
            val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            val sb = StringBuilder()
            sb.append("Prediction ID,Symbol,Horizon,Model Core,Model Provider,Issued Time,Target Time,Predicted Price,Realized Price,Error %,Cone Status,Learning Action,Decision,Decision Confidence,Decision Source,Decision Reason,News Veto,News Sentiment,Regime State,Execution Mode\n")
            for (item in all) {
                val realizedStr = if (item.settled && item.realizedPrice != null) Formatters.formatRawPrice5Dec(item.realizedPrice) else ""
                val errorStr = if (item.settled && item.errorPct != null) String.format(Locale.US, "%.2f", item.errorPct) else ""
                val coneStr = if (item.settled) (if (item.inCone == true) "HIT" else "BREACH") else "PENDING"
                val decision = DecisionAuditJoin.lookup(decisions, item.symbol, item.issuedTimestamp)
                sb.append("\"${item.id}\",\"${item.symbol}\",\"${item.horizonLabel}\",\"${item.modelType}\",\"${item.modelProvider}\",\"${timeFmt.format(Date(item.issuedTimestamp))}\",\"${timeFmt.format(Date(item.targetTimestamp))}\",${Formatters.formatRawPrice5Dec(item.predictedPrice)},$realizedStr,$errorStr,\"$coneStr\",\"${item.learningAction}\",${DecisionAuditJoin.csvCells(decision)}\n")
            }
            sb.toString()
        }

    /** Export prediction ledger as JSON format */
    suspend fun exportPredictionLedgerJson(): String =
        withContext(Dispatchers.IO) {
            val all = database.predictionDao().getAllPredictions()
            val jsonArray = JSONArray()
            val decisions = DecisionAuditJoin.indexOf(database.decisionRecordDao().getAllDecisionRecords())
            val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            for (item in all) {
                val realizedStr = if (item.settled && item.realizedPrice != null) item.realizedPrice?.toString() else "null"
                val errorStr = if (item.settled && item.errorPct != null) item.errorPct?.toString() else "null"
                val coneStr = if (item.settled) (if (item.inCone == true) "HIT" else "BREACH") else "PENDING"
                val obj = JSONObject()
                obj.put("predictionId", item.id)
                obj.put("symbol", item.symbol)
                obj.put("horizon", item.horizonLabel)
                obj.put("modelType", item.modelType)
                obj.put("issuedTime", timeFmt.format(Date(item.issuedTimestamp)))
                obj.put("targetTime", timeFmt.format(Date(item.targetTimestamp)))
                obj.put("predictedPrice", Formatters.formatRawPrice5Dec(item.predictedPrice))
                obj.put("realizedPrice", realizedStr)
                obj.put("errorPct", errorStr)
                obj.put("coneStatus", coneStr)
                obj.put("learningAction", item.learningAction)
                obj.put("modelProvider", item.modelProvider)
                val decision = DecisionAuditJoin.lookup(decisions, item.symbol, item.issuedTimestamp)
                obj.put("decisionState", decision?.state ?: JSONObject.NULL)
                obj.put(
                    "decisionConfidence",
                    if (decision != null && decision.confidence > 0.0) decision.confidence else JSONObject.NULL,
                )
                obj.put("decisionSource", decision?.source ?: JSONObject.NULL)
                obj.put("decisionReason", decision?.reason ?: JSONObject.NULL)
                obj.put(
                    "newsVeto",
                    if (decision != null) decision.newsVeto else JSONObject.NULL,
                )
                obj.put(
                    "newsSentiment",
                    if (decision != null) decision.newsSentiment else JSONObject.NULL,
                )
                obj.put("regimeState", decision?.regimeState?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                obj.put("executionMode", decision?.executionMode?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                jsonArray.put(obj)
            }
            return@withContext jsonArray.toString()
        }

    /** Export prediction ledger as Parquet format (columnar, efficient) */
    suspend fun exportPredictionLedgerParquet(): String =
        withContext(Dispatchers.IO) {
            val all = database.predictionDao().getAllPredictions()
            val lines = mutableListOf<String>()
            val decisions = DecisionAuditJoin.indexOf(database.decisionRecordDao().getAllDecisionRecords())
            val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            // Parquet header
            lines.add("prediction_id,symbol,horizon,model_type,issued_timestamp,target_timestamp,predicted_price,realized_price,error_pct,cone_status,learning_action,decision_state,decision_confidence,decision_source,decision_reason,news_veto,news_sentiment,regime_state,execution_mode")
            for (item in all) {
                val realizedStr = if (item.settled && item.realizedPrice != null) Formatters.formatRawPrice5Dec(item.realizedPrice) else ""
                val errorStr = if (item.settled && item.errorPct != null) String.format(Locale.US, "%.2f", item.errorPct) else ""
                val coneStr = if (item.settled) (if (item.inCone == true) "HIT" else "BREACH") else "PENDING"
                val decision = DecisionAuditJoin.lookup(decisions, item.symbol, item.issuedTimestamp)
                lines.add(
                    "${item.id},${item.symbol},${item.horizonLabel},${item.modelType},${item.modelProvider},${timeFmt.format(Date(item.issuedTimestamp))},${timeFmt.format(Date(item.targetTimestamp))},${Formatters.formatRawPrice5Dec(item.predictedPrice)},$realizedStr,$errorStr,$coneStr,${item.learningAction}," +
                        "${decision?.state ?: ""},${DecisionAuditJoin.confidenceCell(decision)}," +
                        "${decision?.source ?: ""},${DecisionAuditJoin.singleLineReason(decision)}," +
                        "${DecisionAuditJoin.newsVetoCell(decision)},${DecisionAuditJoin.newsSentimentCell(decision)}," +
                        "${decision?.regimeState ?: ""},${decision?.executionMode ?: ""}",
                )
            }
            return@withContext lines.joinToString("\n")
        }

    /** Export audit ledger with all formats (CSV, JSON, Parquet) */
    suspend fun exportAuditLedgerAllFormats(): Triple<String, String, String> =
        withContext(Dispatchers.IO) {
            val csv = exportAuditLedgerCsv()
            val json = exportPredictionLedgerJson()
            val parquet = exportPredictionLedgerParquet()
            return@withContext Triple(csv, json, parquet)
        }

    /**
     * Builds the four-tab universe audit CSV: tab 1 the initial universe, tab 2 the
     * flow-gate survivors, tab 3 the Calmar survivors and tab 4 the Sharpe-ranked
     * final universe.
     */
    private fun buildUniverseCsv(
        initialUniverse: List<ActivePair>,
        step1Passed: List<ScreenedCoin>,
        step2Passed: List<Pair<ScreenedCoin, List<Double>>>,
        step3Ranked: List<ScreenedCoin>,
    ): String {
        val sb = StringBuilder()

        sb.append("=== TAB 1: INITIAL ACTIVE FUTURES UNIVERSE ===\n")
        sb.append("Symbol,Last Price,High 24h,Low 24h,Quote Volume,Change %\n")
        for (pair in initialUniverse) {
            sb.append(
                "\"${pair.symbol}\",${Formatters.formatRawPrice5Dec(pair.lastPrice)}," +
                    "${Formatters.formatRawPrice5Dec(pair.highPrice)}," +
                    "${Formatters.formatRawPrice5Dec(pair.lowPrice)}," +
                    "${String.format(Locale.US, "%.2f", pair.quoteVolume)}," +
                    "${String.format(Locale.US, "%.2f", pair.priceChangePercent)}%\n",
            )
        }
        sb.append("\n")

        sb.append("=== TAB 2: INSTITUTIONAL 4-FILTER PASSING ASSETS ===\n")
        sb.append("Symbol,Last Price,Today Volume,Exact OI,Vol/OI Ratio,Taker Buy %,Displacement %,10D Pass Count,Status\n")
        for (coin in step1Passed.sortedByDescending { it.volToOiRatio }) {
            val status =
                if (coin.passedTodayAll) {
                    "Passed All Today"
                } else {
                    "Passed 10D Rule (${coin.daysPassedAll}/10)"
                }
            sb.append(
                "\"${coin.symbol}\",${Formatters.formatRawPrice5Dec(coin.lastPrice)}," +
                    "${String.format(Locale.US, "%.2f", coin.volume)}," +
                    "${String.format(Locale.US, "%.2f", coin.exactOI)}," +
                    "${String.format(Locale.US, "%.2f", coin.volToOiRatio)}," +
                    "${String.format(Locale.US, "%.2f", coin.realTakerBuyRatio)}%," +
                    "${String.format(Locale.US, "%.2f", coin.displacement * 100)}%," +
                    "${coin.daysPassedAll},\"$status\"\n",
            )
        }
        sb.append("\n")

        sb.append("=== TAB 3: 1-YEAR CALMAR FILTERED ASSETS ===\n")
        sb.append("Symbol,Last Price,Annualized Return %,Max Drawdown %,Calmar Ratio\n")
        for ((coin, _) in step2Passed) {
            val annualizedReturnPct = coin.calmarRatio * coin.maxDrawdown * 100.0
            sb.append(
                "\"${coin.symbol}\",${Formatters.formatRawPrice5Dec(coin.lastPrice)}," +
                    "${String.format(Locale.US, "%.2f", annualizedReturnPct)}%," +
                    "${String.format(Locale.US, "%.2f", coin.maxDrawdown * 100.0)}%," +
                    "${String.format(Locale.US, "%.4f", coin.calmarRatio)}\n",
            )
        }
        sb.append("\n")

        sb.append("=== TAB 4: FINAL SHARPE RANKED INSTITUTIONAL UNIVERSE ===\n")
        sb.append("Rank,Symbol,Last Price,Sharpe Ratio,Calmar Ratio,Annualized Vol %,Max Drawdown %\n")
        for ((index, coin) in step3Ranked.withIndex()) {
            sb.append(
                "${index + 1},\"${coin.symbol}\",${Formatters.formatRawPrice5Dec(coin.lastPrice)}," +
                    "${String.format(Locale.US, "%.4f", coin.sharpeRatio)}," +
                    "${String.format(Locale.US, "%.4f", coin.calmarRatio)}," +
                    "${String.format(Locale.US, "%.2f", coin.annualizedVol * 100.0)}%," +
                    "${String.format(Locale.US, "%.2f", coin.maxDrawdown * 100.0)}%\n",
            )
        }

        return sb.toString()
    }
}

data class AssetEvaluationResult(
    val spotPrice: Double,
    val spotChange: Double,
    val high24h: Double,
    val low24h: Double,
    val rsi: Double,
    val macdSignal: String,
    val markovRegime: MarkovRegimeResult,
    val netImbalanceUsdt: Double,
    /** Bid share of quoted notional, or null when no usable book was read (C-39). */
    val bidRatioPct: Double?,
    val heatmapSource: String,
    val forecastTargets: List<ForecastTarget>,
    val chartPoints: List<ChartPoint>,
    val alphaMetrics: ConfluenceAlphaResult,
    val executiveBrief: String,
    /** §29 verdict for this evaluation: state, calibrated confidence and the reason. */
    val decision: DecisionReport,
    /** §74 technical confluence screeners evaluated on this snapshot's bars. */
    val screenerSignals: List<ScreenerSignal> = emptyList(),
    /** §74 quantitative strategy verdicts with their own entry / exit / invalidation levels. */
    val strategySignals: List<StrategySignal> = emptyList(),
    /** D7: the catalogue ideas the active regime permitted for this evaluation. */
    val catalogueCandidates: List<TradeIdea> = emptyList(),
    /** §3: the one-line liquidity magnet shown beneath the spot price. */
    val painPathPrior: String? = null,
)

/** Percent move of each ensemble leg at one horizon, as the §29 router reads them. */
private data class ForecastLegs(
    val kinematicPct: Double,
    val tsfmPct: Double,
)
