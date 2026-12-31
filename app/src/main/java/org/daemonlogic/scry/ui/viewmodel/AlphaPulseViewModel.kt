package org.daemonlogic.scry.ui.viewmodel

/**
 * The bridge between the engine and the screen.
 *
 * It holds the state the UI draws, forwards user actions (refresh, export,
 * research-mode comparison) to the repository, and survives screen rotation.
 *
 * Spec Ref: §39 User Interface, §38 Export System, §60 Research Mode
 */

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.daemonlogic.scry.data.db.DecisionRecordEntity
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.local.SessionClock
import org.daemonlogic.scry.data.local.SessionStartStore
import org.daemonlogic.scry.data.model.ChartPoint
import org.daemonlogic.scry.data.model.ForecastTarget
import org.daemonlogic.scry.data.model.ModelArtifacts
import org.daemonlogic.scry.data.model.ModelDownloadState
import org.daemonlogic.scry.data.model.ModelDownloadStore
import org.daemonlogic.scry.data.model.ModelFileLocator
import org.daemonlogic.scry.data.model.ModelLoadStatus
import org.daemonlogic.scry.data.model.ScreenedCoin
import org.daemonlogic.scry.data.repository.AlphaPulseRepository
import org.daemonlogic.scry.data.repository.DecisionLedgerJoin
import org.daemonlogic.scry.data.repository.DecisionLedgerRow
import org.daemonlogic.scry.di.ServiceLocator
import org.daemonlogic.scry.domain.adaptive.AdaptiveRuntime
import org.daemonlogic.scry.domain.decision.DecisionReport
import org.daemonlogic.scry.domain.ensemble.EnsembleWeighting
import org.daemonlogic.scry.domain.pattern.PatternLedgerEntry
import org.daemonlogic.scry.domain.quality.MicrostructureGuard
import org.daemonlogic.scry.domain.quant.MarkovRegimeResult
import org.daemonlogic.scry.domain.quant.ModelState
import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.daemonlogic.scry.domain.screener.ScreenedUniverseRefresh
import org.daemonlogic.scry.domain.screener.ScreenedUniverseRevalidation
import org.daemonlogic.scry.domain.screener.UniverseCatalog
import org.daemonlogic.scry.domain.screener.UniverseRefreshOutcome
import org.daemonlogic.scry.domain.strategy.ScreenerSignal
import org.daemonlogic.scry.domain.strategy.StrategySignal
import org.daemonlogic.scry.engine.BackgroundEvaluationEngine
import org.daemonlogic.scry.engine.EvaluationContinuity
import org.daemonlogic.scry.ui.WorkspaceSelectionStore
import org.daemonlogic.scry.ui.model.AppMode
import java.io.File
import java.util.Locale

/** Horizon whose calibrated weights feed the live ensemble (the §29 reference horizon). */
private const val CALIBRATION_REFERENCE_HORIZON = "15m"

/** Log tag for view-model diagnostics. */
private const val TAG = "AlphaPulseViewModel"

/** File name of the exported universe CSV. */
private const val UNIVERSE_CSV_NAME = "AlphaPulse_Filtered_Universe.csv"

data class AlphaPulseUiState(
    val pipelineRunning: Boolean = true,
    val pipelineStepTitle: String = "Step 1: Institutional 4-Filter Screen",
    val pipelineStepSubtitle: String = "Evaluating 10-day institutional flow tape across active universe...",
    val pipelineProgress: Float = 0.05f,
    val pipelineSecondsRemaining: Int = 60,
    val isReady: Boolean = false,
    val screenedCoins: List<ScreenedCoin> = emptyList(),
    /**
     * Full active USDT-perpetual universe before the quant screen. `ALL ACTIVE` reads this
     * list so coins rejected by Calmar/Sharpe become selectable instead of only changing
     * the header chrome.
     */
    val allActiveCoins: List<ScreenedCoin> = emptyList(),
    /**
     * When [allActiveCoins] was last written with a Spot price snapshot, or 0 when
     * unknown. The start screen shows a quick-pick price only while this is fresh.
     */
    val universeUpdatedAtMs: Long = 0L,
    val selectedSymbol: String = "",
    val under10Only: Boolean = false,
    /** v1.1.3: ALL ACTIVE — true bypasses the quant screen and offers every active pair. */
    val showAllActive: Boolean = true,
    /** v1.1.3: midnight background training badge (`Training (00:00 BG)...` / `Models Updated HH:MM`). */
    val backgroundTrainingStatus: String = "Idle",
    val spotPrice: Double = 0.0,
    val spotChange: Double = 0.0,
    val high24h: Double = 0.0,
    val low24h: Double = 0.0,
    val modelState: ModelState = ModelState(),
    val totalSettledForCoin: Int = 0,
    val coneHitRateForCoin: Double? = null,
    val rsi: Double = 50.0,
    val macdSignal: String = "--",
    val markovRegime: MarkovRegimeResult? = null,
    val netImbalanceUsdt: Double = 0.0,
    /**
     * Share of quoted notional on the bid, or null when no book has been read.
     *
     * Null is the workspace's way of saying "not observed". It must never be filled with
     * one half: a default of 50.0 showed a perfectly balanced book for a coin whose depth
     * call had failed (C-39).
     */
    val bidRatioPct: Double? = null,
    val heatmapSource: String = "--",
    val alphaPoc: Double = 0.0,
    val alphaVah: Double = 0.0,
    val alphaVal: Double = 0.0,
    val ltfHitRate: Double? = null,
    val mtfHitRate: Double? = null,
    val htfHitRate: Double? = null,
    val forecastTargets: List<ForecastTarget> = emptyList(),
    val chartPoints: List<ChartPoint> = emptyList(),
    val executiveBrief: String = "",
    /** §29 verdict for the selected asset: null until the first evaluation completes. */
    val decision: DecisionReport? = null,
    /** True while an evaluation triggered by the current selection is in flight. */
    val isEvaluating: Boolean = false,
    /** Last error from a selection-triggered evaluation, if any. */
    val evaluationError: String? = null,
    /**
     * The newest recorded §29 verdicts for the selected asset, newest first.
     *
     * Read from the same table the audit export joins on, so the log on screen and
     * a CSV row attribute their decision to the same record.
     */
    val decisionHistory: List<DecisionRecordEntity> = emptyList(),
    /**
     * The same verdicts, graded against the price ledger's settlement (C-29).
     *
     * A verdict has no settlement of its own: it is a call about the horizon it
     * references, and the price ledger already settles that call. This list is what the
     * decisions ledger renders, so a row can show PENDING / HIT / MISS instead of
     * staying "recorded" forever.
     */
    val decisionLedger: List<DecisionLedgerRow> = emptyList(),
    val sessionElapsedSeconds: Long = 0L,
    /** C-92: the evaluation heartbeat's last interruption, or null when continuous. */
    val evaluationContinuity: String? = null,
    val isLTFReady: Boolean = false,
    val isMTFReady: Boolean = false,
    val isHTFReady: Boolean = false,
    /** C-93: settled samples per readiness tier, for the badge's `n/10` progress. */
    val ltfSettled: Int = 0,
    val mtfSettled: Int = 0,
    val htfSettled: Int = 0,
    val horizonFilter: String = "ALL",
    val predictions: List<PredictionEntity> = emptyList(),
    /**
     * §73: the selected asset's pattern predictions, in boundary order.
     *
     * A separate list from [predictions] on purpose — the price ledger is the unmodified
     * baseline, so the secondary table must never be merged into it.
     */
    val patternLedger: List<PatternLedgerEntry> = emptyList(),
    /**
     * §74 auxiliary confluence screeners and quantitative strategy verdicts for the
     * snapshot on screen. Computed once per evaluation on the same bars as the ledgers.
     */
    val screenerSignals: List<ScreenerSignal> = emptyList(),
    val strategySignals: List<StrategySignal> = emptyList(),
    /**
     * §3: the liquidity magnet the order-book path points at, rendered under the
     * spot price. Null when the path has no measurable direction.
     */
    val painPathPrior: String? = null,
    val showRefreshDialog: Boolean = false,
    val appMode: AppMode = AppMode.ALPHA_PULSE,
    val snackbarMessage: String? = null,
    val modelDownloads: Map<String, ModelDownloadState> = emptyMap(),
    /** Last first-load Chronos-3 download failure, or null while retrying/succeeded. */
    val chronosDownloadError: String? = null,
    val mountedModelIds: List<String> = emptyList(),
    /**
     * The mounted Cactus Needle 3 checkpoint, or null when it is not downloaded.
     *
     * The on-device engine (§30) cannot run without this file, so the screen asks the
     * engine whether it can run *this* path rather than assuming a download worked.
     */
    val needle3WeightsPath: String? = null,
)

/**
 * C-38: choosing a coin is a hard boundary in the workspace.
 *
 * Everything below is per-asset. Before this existed, `selectCoin` copied four prices and
 * left the rest of the workspace in place, so the previous coin's chart, cone, verdict,
 * readiness badges and hit rates stayed on screen under the new symbol until the next
 * evaluation landed — and an evaluation already in flight for the previous coin landed
 * after the switch on top of all of it.
 */
internal fun AlphaPulseUiState.withSelection(
    symbol: String,
    coin: ScreenedCoin,
): AlphaPulseUiState =
    copy(
        selectedSymbol = symbol,
        spotPrice = coin.lastPrice,
        spotChange = coin.priceChangePercent,
        high24h = coin.highPrice,
        low24h = coin.lowPrice,
        // Per-asset readings are cleared, not carried over under a new symbol.
        rsi = 50.0,
        macdSignal = "--",
        markovRegime = null,
        netImbalanceUsdt = 0.0,
        bidRatioPct = null,
        heatmapSource = "--",
        alphaPoc = 0.0,
        alphaVah = 0.0,
        alphaVal = 0.0,
        forecastTargets = emptyList(),
        chartPoints = emptyList(),
        executiveBrief = "",
        decision = null,
        painPathPrior = null,
        screenerSignals = emptyList(),
        strategySignals = emptyList(),
        // Readiness and cone accuracy are earned per coin.
        totalSettledForCoin = 0,
        coneHitRateForCoin = null,
        ltfHitRate = null,
        mtfHitRate = null,
        htfHitRate = null,
        isLTFReady = false,
        isMTFReady = false,
        isHTFReady = false,
        predictions = emptyList(),
        horizonFilter = "ALL",
        decisionHistory = emptyList(),
        decisionLedger = emptyList(),
        patternLedger = emptyList(),
        // Reset per asset, then re-establish the mounted-member split.
        modelState =
            ModelState().also {
                EnsembleWeighting.rebalanceForMountedModels(it, ModelDownloadStore.readyModelIds())
            },
    )

/**
 * True when a completed evaluation still describes what the user has selected.
 *
 * The cycle reads the symbol once and writes its result back afterwards; without this
 * check a BTCUSDT evaluation that finished after an ETHUSDT selection replaced the new
 * coin's numbers with the old coin's.
 */
internal fun AlphaPulseUiState.acceptsEvaluation(evaluatedSymbol: String): Boolean = evaluatedSymbol.isNotBlank() && selectedSymbol == evaluatedSymbol

/**
 * Restarts the live evaluation work after Reset clears the price prediction ledger.
 *
 * A selected coin gets a fresh evaluation, which also starts the cycle loop. A blank
 * selection still restarts the cycle loop so later selections keep ticking.
 */
internal fun restartLiveCycleAfterLedgerReset(
    selectedSymbol: String,
    startSelectedEvaluation: (String) -> Unit,
    startCycle: () -> Unit,
) {
    if (selectedSymbol.isNotBlank()) {
        startSelectedEvaluation(selectedSymbol)
    } else {
        startCycle()
    }
}

/**
 * Applies the two universe switches without touching either source list.
 *
 * `ALL ACTIVE` and `<= $10 Only` are independent: the full active list is the base for the
 * former, the quant-screened list for the latter, and [UniverseCatalog] composes them
 * fresh on every read. Nothing is cached on the state, so switching back restores the
 * screened list and loading a new active snapshot cannot leave old rows behind.
 */
internal fun AlphaPulseUiState.withUniverseSwitches(
    showAllActive: Boolean = this.showAllActive,
    under10Only: Boolean = this.under10Only,
): AlphaPulseUiState = copy(showAllActive = showAllActive, under10Only = under10Only)

/** The dropdown rows for [query], including the selected coin safety rule (C-99). */
internal fun AlphaPulseUiState.visibleUniverse(query: String = ""): List<ScreenedCoin> =
    UniverseCatalog.visible(
        screenedCoins = screenedCoins,
        activeCoins = allActiveCoins,
        selectedSymbol = selectedSymbol,
        under10Only = under10Only,
        showAllActive = showAllActive,
        query = query,
    )

/** The rows after both switches, without the selected-coin safety rule (CSV export). */
internal fun AlphaPulseUiState.universeCandidates(): List<ScreenedCoin> =
    UniverseCatalog.candidates(
        screenedCoins = screenedCoins,
        activeCoins = allActiveCoins,
        showAllActive = showAllActive,
        under10Only = under10Only,
    )

/** Accuracy and readiness numbers derived from one coin's predictions. */
internal data class PredictionReadiness(
    val totalSettled: Int,
    val coneHitRatePct: Double?,
    val ltfHitRatePct: Double?,
    val ltfSettled: Int,
    val mtfHitRatePct: Double?,
    val mtfSettled: Int,
    val htfHitRatePct: Double?,
    val htfSettled: Int,
    val isLtfReady: Boolean,
    val isMtfReady: Boolean,
    val isHtfReady: Boolean,
)

/**
 * Computes hit rates and readiness badges for [predictions].
 *
 * LTF covers 1m+5m, MTF covers 15m+30m and HTF covers 1h. The count-based gates are
 * the original readiness rule; a tier can also qualify with a >= 60% cone hit rate
 * over at least 10 settled predictions, so one lucky hit never lights a badge.
 */
internal fun predictionReadiness(predictions: List<PredictionEntity>): PredictionReadiness {
    val settled = predictions.filter { it.settled }

    fun tierRate(horizons: Set<String>): Pair<Double?, Int> {
        val tierSettled = settled.filter { it.horizonId in horizons }
        return coneHitRatePct(tierSettled) to tierSettled.size
    }

    fun passesHitGate(
        rate: Double?,
        n: Int,
    ): Boolean = rate != null && n >= 10 && rate >= 60.0

    val (ltfRate, ltfN) = tierRate(setOf("1m", "5m"))
    val (mtfRate, mtfN) = tierRate(setOf("15m", "30m"))
    val (htfRate, htfN) = tierRate(setOf("1h"))

    val count1m = settled.count { it.horizonId == "1m" }
    val count5m = settled.count { it.horizonId == "5m" }
    val count15m = settled.count { it.horizonId == "15m" }
    val count30m = settled.count { it.horizonId == "30m" }
    val count1h = settled.count { it.horizonId == "1h" }

    return PredictionReadiness(
        totalSettled = settled.size,
        coneHitRatePct = coneHitRatePct(settled),
        ltfHitRatePct = ltfRate,
        ltfSettled = ltfN,
        mtfHitRatePct = mtfRate,
        mtfSettled = mtfN,
        htfHitRatePct = htfRate,
        htfSettled = htfN,
        isLtfReady = (count1m >= 2 && count5m >= 1) || passesHitGate(ltfRate, ltfN),
        isMtfReady = (count15m >= 2 && count30m >= 1) || passesHitGate(mtfRate, mtfN),
        isHtfReady = (count30m >= 2 && count1h >= 1) || passesHitGate(htfRate, htfN),
    )
}

/** Share of [settled] predictions whose realized price landed inside the cone. */
private fun coneHitRatePct(settled: List<PredictionEntity>): Double? =
    if (settled.isEmpty()) {
        null
    } else {
        settled.count { it.inCone == true }.toDouble() / settled.size * 100.0
    }

/**
 * The notice shown when a refresh did not replace the universe, or null on success.
 *
 * A silent ticker is reported as a failed refresh; a venue that answered and admitted
 * nothing is reported as a screen with no qualifiers. The funnel summary is appended
 * when present.
 */
internal fun retainedUniverseNotice(
    outcome: UniverseRefreshOutcome,
    cachedAgeLabel: String?,
    funnelSummary: String?,
): String? =
    when (outcome) {
        UniverseRefreshOutcome.KEPT_PREVIOUS ->
            "Universe refresh failed — still showing the universe from $cachedAgeLabel"
        UniverseRefreshOutcome.NOTHING_QUALIFIED ->
            "No coin passed the screen this run — still showing the universe from $cachedAgeLabel"
        UniverseRefreshOutcome.NO_DATA ->
            "Universe refresh failed — no cached universe to show"
        UniverseRefreshOutcome.NOTHING_QUALIFIED_NO_CACHE ->
            "No coin passed the screen this run — nothing cached to fall back on"
        UniverseRefreshOutcome.REFRESHED -> null
    }?.let { notice ->
        funnelSummary?.takeIf { it.isNotBlank() }?.let { "$notice · $it" } ?: notice
    }

/** The universe CSV offered by the export button: a header plus every visible coin. */
internal fun universeCsv(rows: List<ScreenedCoin>): String =
    buildString {
        appendLine("symbol,lastPrice,calmarRatio,sharpeRatio,volume")
        rows.forEach { coin ->
            appendLine(
                listOf(
                    coin.symbol,
                    coin.lastPrice,
                    coin.calmarRatio,
                    coin.sharpeRatio,
                    coin.volume,
                ).joinToString(","),
            )
        }
    }

/** CSV for the selected asset's pattern ledger rows, as the export button writes it. */
internal fun patternLedgerCsv(
    entries: List<PatternLedgerEntry>,
    selectedSymbol: String,
): String {
    val baseAsset = selectedSymbol.removeSuffix("USDT")
    val scopedEntries =
        if (baseAsset.isNotBlank()) {
            entries.filter { it.asset.equals(baseAsset, ignoreCase = true) }
        } else {
            entries
        }
    return buildString {
        appendLine("timestamp,symbol,horizon,predictedPattern,realizedPattern,fitLoss,inCone")
        for (entry in scopedEntries) {
            val timestamp = String.format(Locale.US, "%d", entry.issuedTimestamp)
            val symbol = entry.asset.removeSuffix("USDT")
            val fitLoss = entry.fitLoss?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
            // Same rule the screen counts: a settled row that matched its prediction.
            val inCone =
                if (entry.settled && entry.realizedPattern == entry.predictedPatternName) {
                    "true"
                } else {
                    ""
                }
            append(
                "$timestamp,$symbol,${entry.horizon},${entry.predictedPatternName}," +
                    "${entry.realizedPattern.orEmpty()},$fitLoss,$inCone\n",
            )
        }
    }
}

/** CSV for the trade-decision ledger rows, as the export button writes them. */
internal fun decisionLedgerCsv(rows: List<DecisionLedgerRow>): String =
    buildString {
        appendLine("issued_at,symbol,horizon,state,confidence,source,reason,result,realized")
        for (row in rows) {
            val record = row.record
            val result =
                when (row.hit) {
                    true -> "HIT"
                    false -> "MISS"
                    null -> "PENDING"
                }
            val realized = row.realizedPrice?.let { String.format(Locale.US, "%.5f", it) }.orEmpty()
            append(
                "${record.issuedTimestamp},${record.symbol},${record.referenceHorizon}," +
                    "${record.state},${String.format(Locale.US, "%.4f", record.confidence)}," +
                    "${record.source},\"${record.reason.replace("\"", "'")}\",$result,$realized\n",
            )
        }
    }

class AlphaPulseViewModel(
    application: Application,
) : AndroidViewModel(application) {
    // Resolved through the ServiceLocator seam so tests can substitute an
    // in-memory graph before any component touches the production wiring.
    private val repository: AlphaPulseRepository =
        ServiceLocator.graph(application).repository

    private val _uiState = MutableStateFlow(AlphaPulseUiState())
    val uiState: StateFlow<AlphaPulseUiState> = _uiState.asStateFlow()

    private var sessionTimerJob: Job? = null
    private var assetCycleJob: Job? = null

    /** Dedicated job for the evaluation triggered by a coin selection, so a switch can
     *  cancel and supersede an evaluation still running for the previous symbol. */
    private var evaluationJob: Job? = null
    private var countdownJob: Job? = null
    private var chronosDownloadJob: Job? = null
    private var calibrationJob: Job? = null
    private var activeUniverseJob: Job? = null

    /** In-flight guard for the once-per-load active coin universe fetch. */
    private var activeCoinsLoadJob: Job? = null

    /** Prediction rows that already saved, or attempted to save, their observed quote. */
    private val observedQuoteRowIds = mutableSetOf<String>()

    /**
     * C-71: the session clock is persisted, so a recreated view model resumes it instead
     * of restarting the header at 00:00:00 (which made the displayed session go backwards).
     */
    private val sessionStore = SessionStartStore.from(application)
    private val sessionStartTimestamp = sessionStore.startOrBegin(System.currentTimeMillis())

    /**
     * C-62: this screen is the workspace's only selector, so its pick is published to the
     * one store the campaign engine reads. It also boots from that store, so reopening
     * the app (or the workspace) no longer re-selects the cache's first row.
     */
    private val selectionStore = WorkspaceSelectionStore.shared

    init {
        // C-62: restore the persisted selection before anything reads it.
        selectionStore.attach(application)
        ModelDownloadStore.init(application)
        // C-92: the session clock measures uptime; this reports the evaluation loop's
        // interruptions so the two cannot be read as the same thing.
        viewModelScope.launch {
            BackgroundEvaluationEngine.heartbeat.collect { heartbeat ->
                val label = EvaluationContinuity.label(heartbeat, System.currentTimeMillis())
                _uiState.update { it.copy(evaluationContinuity = label) }
            }
        }
        viewModelScope.launch {
            AdaptiveRuntime.status.collect { status ->
                _uiState.update { it.copy(backgroundTrainingStatus = status.label()) }
            }
        }
        val mounted = EnsembleWeighting.mountedExtraIds(ModelDownloadStore.readyModelIds())
        _uiState.update { state ->
            state.copy(
                modelDownloads = ModelDownloadStore.states.value,
                mountedModelIds = mounted,
                needle3WeightsPath = needle3WeightsPathFor(ModelDownloadStore.states.value),
                modelState =
                    ModelState().also {
                        EnsembleWeighting.rebalanceForMountedModels(it, mounted)
                    },
            )
        }
        observeModelDownloads()
        viewModelScope.launch {
            repository.syncMountedTsfmModels(ModelDownloadStore.readyModelIds())
        }
        startSessionTimer()
        observePredictions()
        observeDecisionHistory()
        observePatternLedger()
        observeWebSocketTelemetry()
        // C-62: a selection made elsewhere (or restored) reaches this screen too.
        observeSelectionStore()
        // C-62/A4: the screening pipeline starts when the AlphaPulse tab is first shown,
        // not when the view model is constructed, so opening the Dashboard no longer
        // re-runs the screen underneath the operator.
    }

    /** Starts the screening pipeline once, the first time the AlphaPulse surface is shown. */
    fun ensureBooted() {
        if (bootStarted) return
        bootStarted = true
        bootPipeline()
        // Scry PRD: load cached active coins immediately and validate once per load.
        ensureActiveCoinsLoaded()
        // Scry PRD Feature 1: first-load Chronos-3 download runs non-blocking on launch.
        ensureChronosDownload()
    }

    /**
     * Starts the verified Chronos-3 Mini download with bounded retry/backoff.
     * No-op when the model is mounted or a transfer is already running.
     */
    private fun ensureChronosDownload(force: Boolean = false) {
        if (chronosDownloadJob?.isActive == true) return
        val status = ModelDownloadStore.stateOf(ModelArtifacts.CHRONOS.modelId).status
        if (!force && status != ModelLoadStatus.NOT_DOWNLOADED) return
        chronosDownloadJob =
            viewModelScope.launch {
                var backoffMs = 2_000L
                for (attempt in 1..3) {
                    try {
                        _uiState.update { it.copy(chronosDownloadError = null) }
                        ModelDownloadStore.download(ModelArtifacts.CHRONOS.modelId)
                        return@launch
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (attempt == 3) {
                            _uiState.update {
                                it.copy(chronosDownloadError = e.message ?: e.javaClass.simpleName)
                            }
                            return@launch
                        }
                        delay(backoffMs)
                        backoffMs *= 2
                    }
                }
            }
    }

    /** User-triggered retry from the non-blocking download banner. */
    fun retryChronosDownload() {
        chronosDownloadJob?.cancel()
        ensureChronosDownload(force = true)
    }

    private var bootStarted = false

    /**
     * Fetches the full active universe off the evaluation cycle.
     *
     * A fresh screen already returns it; this fills the gap after a warm launch that
     * reused a cached screened universe, and when `ALL ACTIVE` is tapped before that fetch
     * has finished. A failed fetch leaves the previous list rather than clearing it.
     */
    private fun refreshActiveUniverseInBackground() {
        if (activeUniverseJob?.isActive == true) return
        activeUniverseJob =
            viewModelScope.launch {
                val coins =
                    runCatching { repository.loadActiveUniverse() }
                        .onFailure { Log.w(TAG, "Active universe refresh failed: ${it.message}") }
                        .getOrNull()
                        .orEmpty()
                if (coins.isNotEmpty()) {
                    _uiState.update { it.copy(allActiveCoins = coins, universeUpdatedAtMs = System.currentTimeMillis()) }
                }
            }
    }

    /**
     * Scry PRD: load the cached active (non-dead) coin universe immediately on startup,
     * check its validity once (coalesced by the in-flight guard), and refresh + store it
     * only when missing, stale or invalid. Search, toggles and coin switches never
     * trigger a new fetch.
     */
    fun ensureActiveCoinsLoaded(force: Boolean = false) {
        if (activeCoinsLoadJob?.isActive == true) return
        activeCoinsLoadJob =
            viewModelScope.launch {
                val cached = loadCachedActiveCoinsIntoState()
                val cacheIsValid =
                    runCatching { repository.isCoinUniverseValid() }
                        .onFailure { Log.w(TAG, "Coin universe validation failed: ${it.message}") }
                        .getOrDefault(false)
                if (!force && cacheIsValid && cached.isNotEmpty()) return@launch

                val fresh =
                    runCatching { repository.refreshActiveCoins() }
                        .onFailure { Log.w(TAG, "Coin universe refresh failed: ${it.message}") }
                        .getOrNull()
                        .orEmpty()
                if (fresh.isNotEmpty()) {
                    _uiState.update { it.copy(allActiveCoins = fresh, universeUpdatedAtMs = System.currentTimeMillis()) }
                }
            }
    }

    /** Shows the cached active coins immediately and returns them for validation. */
    private suspend fun loadCachedActiveCoinsIntoState(): List<ScreenedCoin> {
        val cached =
            runCatching { repository.loadCachedActiveCoins() }
                .onFailure { Log.w(TAG, "Could not read cached active coins: ${it.message}") }
                .getOrNull()
                .orEmpty()
        if (cached.isNotEmpty()) {
            _uiState.update { it.copy(allActiveCoins = cached, universeUpdatedAtMs = System.currentTimeMillis()) }
        }
        return cached
    }

    /**
     * C-62: this view model is not the only writer of the shared selection (the engine
     * records its own adoptions), so it follows the store as well as publishing to it.
     */
    private fun observeSelectionStore() {
        viewModelScope.launch {
            selectionStore.selectedSymbol.collect { symbol ->
                if (symbol.isNullOrBlank()) return@collect
                if (symbol == _uiState.value.selectedSymbol) return@collect
                val state = _uiState.value
                if (state.screenedCoins.none { it.symbol == symbol } &&
                    state.allActiveCoins.none { it.symbol == symbol }
                ) {
                    return@collect
                }
                selectCoin(symbol)
            }
        }
    }

    /**
     * Resolves the Needle 3 checkpoint path once the download is genuinely ready.
     *
     * A download is READY only after its size and SHA-256 were verified, so this
     * hands the engine a file it can trust. Anything less returns null and the run
     * path reports "no checkpoint mounted" instead of trying to execute a partial
     * file.
     */
    private fun needle3WeightsPathFor(downloads: Map<String, ModelDownloadState>): String? {
        if (downloads["needle3"]?.status != ModelLoadStatus.READY) return null
        return ModelFileLocator.locate("needle3", getApplication())?.absolutePath
    }

    /** Mirrors persisted download state into the UI and rebalances on every new mount. */
    private fun observeModelDownloads() {
        viewModelScope.launch {
            var previouslyMounted =
                EnsembleWeighting.mountedExtraIds(ModelDownloadStore.readyModelIds()).toSet()
            ModelDownloadStore.states.collect { downloads ->
                val readyIds =
                    downloads.values
                        .filter { it.status == ModelLoadStatus.READY }
                        .map { it.modelId }
                        .sorted()
                val mounted = EnsembleWeighting.mountedExtraIds(readyIds)
                val newlyMounted = mounted.filter { it !in previouslyMounted }

                _uiState.update { state ->
                    // Fresh instance so recomposition observes the rebalanced weights.
                    val rebalanced = state.modelState.copy()
                    if (newlyMounted.isNotEmpty()) {
                        EnsembleWeighting.rebalanceForMountedModels(rebalanced, mounted)
                    }
                    state.copy(
                        modelDownloads = downloads,
                        mountedModelIds = mounted,
                        needle3WeightsPath = needle3WeightsPathFor(downloads),
                        modelState = rebalanced,
                    )
                }

                if (mounted.toSet() != previouslyMounted) {
                    viewModelScope.launch { repository.syncMountedTsfmModels(mounted) }
                }

                if (newlyMounted.isNotEmpty()) {
                    val label =
                        newlyMounted.first().let { id ->
                            ModelArtifacts.byId(id)?.displayName ?: id
                        }
                    _uiState.update {
                        it.copy(
                            snackbarMessage =
                                "$label mounted — ensemble expanded to " +
                                    "${EnsembleWeighting.activeModelCount(mounted)} models",
                        )
                    }

                    // Mounting W4 changes the ensemble split, so recalibrate the active asset.
                    val active = _uiState.value.selectedSymbol
                    if (active.isNotBlank()) calibrateSelectedCoin(active)
                }
                previouslyMounted = mounted.toSet()
            }
        }
    }

    private fun observeWebSocketTelemetry() {
        viewModelScope.launch {
            repository.wsManager.telemetryFlow.collect { live ->
                if (live != null && live.symbol.equals(_uiState.value.selectedSymbol, ignoreCase = true)) {
                    // The stream's own share is quoted only after §35 accepts the book it
                    // came from; an empty, stale, crossed or shallow book reads as null.
                    val reading =
                        MicrostructureGuard.assess(
                            bids = live.bids.map { it.price to it.quantity },
                            asks = live.asks.map { it.price to it.quantity },
                            bookTimestampMs = live.lastUpdateTimestamp,
                            nowMs = System.currentTimeMillis(),
                        )
                    _uiState.update { state ->
                        // Same boundary as the evaluation cycle: a tick that was emitted for
                        // the previous coin must not land under the new selection.
                        if (!state.acceptsEvaluation(live.symbol)) {
                            state
                        } else {
                            state.copy(
                                spotPrice = if (live.spotPrice > 0.0) live.spotPrice else state.spotPrice,
                                netImbalanceUsdt = reading.netImbalanceUsdt,
                                bidRatioPct = reading.bidRatioPct,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startSessionTimer() {
        sessionTimerJob?.cancel()
        sessionTimerJob =
            viewModelScope.launch {
                while (isActive) {
                    delay(1000)
                    val elapsed =
                        SessionClock.elapsedSeconds(
                            sessionStartTimestamp,
                            System.currentTimeMillis(),
                        )
                    _uiState.update { it.copy(sessionElapsedSeconds = elapsed) }
                }
            }
    }

    private fun observePredictions() {
        viewModelScope.launch {
            uiState
                .map { it.selectedSymbol }
                .distinctUntilChanged()
                .collectLatest { symbol ->
                    // Re-key on selection: no coin means no rows, and a coin switch drops
                    // the previous coin's snapshot before the new symbol's query emits.
                    _uiState.update { state ->
                        if (symbol.isBlank() || state.selectedSymbol == symbol) {
                            state.withClearedPredictions()
                        } else {
                            state
                        }
                    }
                    if (symbol.isBlank()) return@collectLatest

                    repository.getPredictionsBySymbolFlow(symbol).collect { coinList ->
                        _uiState.update { state ->
                            // A late emission from a superseded symbol is refused, not shown.
                            if (state.selectedSymbol != symbol) return@update state
                            val scopedList = coinList.filter { it.symbol == symbol }
                            val readiness = predictionReadiness(scopedList)
                            val next =
                                state.copy(
                                    predictions = scopedList,
                                    totalSettledForCoin = readiness.totalSettled,
                                    coneHitRateForCoin = readiness.coneHitRatePct,
                                    ltfHitRate = readiness.ltfHitRatePct,
                                    mtfHitRate = readiness.mtfHitRatePct,
                                    htfHitRate = readiness.htfHitRatePct,
                                    isLTFReady = readiness.isLtfReady,
                                    isMTFReady = readiness.isMtfReady,
                                    isHTFReady = readiness.isHtfReady,
                                    ltfSettled = readiness.ltfSettled,
                                    mtfSettled = readiness.mtfSettled,
                                    htfSettled = readiness.htfSettled,
                                )
                            // A settlement in the price ledger is what settles the verdicts that
                            // rode on that forecast, so regrade whenever either list changes.
                            next.copy(
                                decisionLedger = DecisionLedgerJoin.settle(next.decisionHistory, next.predictions),
                            )
                        }
                    }
                }
        }
    }

    /** Clears the per-coin price ledger snapshot and its derived readiness counters. */
    private fun AlphaPulseUiState.withClearedPredictions(): AlphaPulseUiState =
        copy(
            predictions = emptyList(),
            horizonFilter = "ALL",
            totalSettledForCoin = 0,
            coneHitRateForCoin = null,
            ltfHitRate = null,
            mtfHitRate = null,
            htfHitRate = null,
            isLTFReady = false,
            isMTFReady = false,
            isHTFReady = false,
            ltfSettled = 0,
            mtfSettled = 0,
            htfSettled = 0,
            decisionLedger = DecisionLedgerJoin.settle(decisionHistory, emptyList()),
        )

    /**
     * §21/§29: follow the selected asset's recorded verdicts.
     *
     * A new symbol cancels the previous query rather than mixing two histories, and
     * a new evaluation re-emits on its own because the DAO is a Flow over the table
     * the repository writes.
     */
    private fun observeDecisionHistory() {
        viewModelScope.launch {
            uiState
                .map { it.selectedSymbol }
                .distinctUntilChanged()
                .collectLatest { symbol ->
                    if (symbol.isBlank()) {
                        _uiState.update { it.copy(decisionHistory = emptyList()) }
                        return@collectLatest
                    }
                    // Drop the previous asset's verdicts before the new query emits.
                    _uiState.update { state ->
                        if (state.selectedSymbol != symbol) {
                            state
                        } else {
                            state.copy(decisionHistory = emptyList(), decisionLedger = emptyList())
                        }
                    }
                    repository.getDecisionHistoryFlow(symbol).collect { records ->
                        _uiState.update { state ->
                            val next = state.copy(decisionHistory = records)
                            next.copy(
                                decisionLedger = DecisionLedgerJoin.settle(next.decisionHistory, next.predictions),
                            )
                        }
                    }
                }
        }
    }

    /**
     * §73: follow the selected asset's pattern ledger.
     *
     * Same symbol-switch semantics as the decision history: a new asset cancels the previous
     * query instead of mixing two assets' predictions in one table.
     */
    private fun observePatternLedger() {
        viewModelScope.launch {
            uiState
                .map { it.selectedSymbol }
                .distinctUntilChanged()
                .collectLatest { symbol ->
                    if (symbol.isBlank()) {
                        _uiState.update { it.copy(patternLedger = emptyList()) }
                        return@collectLatest
                    }
                    // Drop the previous asset's pattern rows before the new query emits.
                    _uiState.update { state ->
                        if (state.selectedSymbol != symbol) {
                            state
                        } else {
                            state.copy(patternLedger = emptyList())
                        }
                    }
                    repository.patternLedgerFlow(symbol).collect { rows ->
                        _uiState.update { it.copy(patternLedger = rows) }
                    }
                }
        }
    }

    /** Clears the pattern table and its learned heads; the price ledger is untouched. */
    fun clearPatternLedger() {
        viewModelScope.launch {
            repository.clearPatternLedger()
            _uiState.update { it.copy(patternLedger = emptyList()) }
        }
    }

    /**
     * Shows the cached universe immediately, then revalidates it.
     *
     * C-37: a universe younger than [ScreenedUniverseRevalidation.TTL_MILLIS] is served
     * as-is, so resuming the app does not re-run a 250-pair scan; a manual refresh passes
     * [forceRefresh] and always screens.
     */
    fun bootPipeline(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            // Instant startup from the Room cache, with its age.
            if (showFreshCachedUniverse(forceRefresh)) return@launch

            startScreeningBanner()
            val refresh =
                try {
                    repository.runInstitutionalScreening { title, subtitle, progress ->
                        _uiState.update {
                            it.copy(
                                pipelineStepTitle = title,
                                pipelineStepSubtitle = subtitle,
                                pipelineProgress = progress,
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    countdownJob?.cancel()
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Universe screening failed: ${e.message}", e)
                    countdownJob?.cancel()
                    _uiState.update {
                        it.copy(
                            pipelineRunning = false,
                            pipelineProgress = 1.0f,
                            isReady = true,
                            snackbarMessage =
                                "Universe refresh failed — ${e.message ?: "unknown error"}",
                        )
                    }
                    return@launch
                }
            applyScreeningRefresh(refresh)
        }
    }

    /**
     * Shows the cached universe immediately. Returns true when the cache is fresh enough
     * to reuse, so the caller can skip the scan.
     */
    private suspend fun showFreshCachedUniverse(forceRefresh: Boolean): Boolean {
        val cached = repository.loadCachedScreenedUniverse() ?: return false
        // Scry PRD Feature 2: launch stays on the coin selector until the user chooses
        // a coin; loading the cache must not auto-select a row.
        _uiState.update { it.copy(screenedCoins = cached.coins, isReady = true) }
        if (forceRefresh || !cached.isFresh(System.currentTimeMillis())) return false
        _uiState.update { it.copy(pipelineRunning = false, pipelineProgress = 1.0f) }
        // ensureActiveCoinsLoaded() loads the cached active universe and refreshes it
        // only when the Room cache is stale or invalid. Do not fire a second network
        // fetch here: a warm launch used to re-download the large ticker/exchangeInfo
        // payload because this raced with the cache load.
        return true
    }

    /** Shows the progress banner with its 60-second countdown. */
    private fun startScreeningBanner() {
        _uiState.update {
            it.copy(
                pipelineRunning = true,
                pipelineSecondsRemaining = 60,
                pipelineProgress = 0.05f,
            )
        }
        countdownJob?.cancel()
        countdownJob =
            viewModelScope.launch {
                var seconds = 60
                while (seconds > 0 && isActive) {
                    delay(1_000)
                    seconds--
                    _uiState.update { it.copy(pipelineSecondsRemaining = seconds) }
                }
            }
    }

    /** Publishes a finished screening run: rows, active universe and any retained notice. */
    private fun applyScreeningRefresh(refresh: ScreenedUniverseRefresh) {
        countdownJob?.cancel()
        val screened = refresh.snapshot?.coins.orEmpty()
        val notice =
            retainedUniverseNotice(
                outcome = refresh.outcome,
                cachedAgeLabel = refresh.snapshot?.ageLabel(System.currentTimeMillis()),
                funnelSummary = refresh.funnel?.summary(),
            )
        _uiState.update { state ->
            state.copy(
                pipelineRunning = false,
                pipelineProgress = 1.0f,
                isReady = true,
                screenedCoins = screened,
                // A successful run replaces the full active list outright; a failed
                // run (empty list) keeps what was loaded before, like the cache rule.
                allActiveCoins = refresh.activeCoins.ifEmpty { state.allActiveCoins },
                universeUpdatedAtMs = if (refresh.activeCoins.isNotEmpty()) System.currentTimeMillis() else state.universeUpdatedAtMs,
                snackbarMessage = notice ?: state.snackbarMessage,
            )
        }
        // Scry PRD Feature 2: no automatic selection after a universe refresh.
        // Selecting a coin is the only transition into the results tab.
    }

    fun selectCoin(symbol: String) {
        val state = _uiState.value
        // A coin visible only under ALL ACTIVE is selectable too; prefer the screened row
        // when the symbol is in both because it carries the quant metrics. Reference
        // rows from the start-state fallback are selectable on a clean/offline launch.
        val coin = resolveSelectableCoin(state, symbol)
        if (coin == null) {
            Log.w(TAG, "Ignoring selection of unknown coin $symbol")
            return
        }
        // Publish the selected screen state first so the shared-selection observer sees
        // the new symbol and does not start a second evaluation for the same pick.
        _uiState.update { current ->
            val active =
                if (current.allActiveCoins.any { it.symbol == symbol }) {
                    current.allActiveCoins
                } else {
                    current.allActiveCoins + coin
                }
            current
                .copy(allActiveCoins = active, universeUpdatedAtMs = if (current.universeUpdatedAtMs > 0L) current.universeUpdatedAtMs else System.currentTimeMillis())
                .withSelection(symbol, coin)
                .copy(isEvaluating = true, evaluationError = null)
        }
        // C-62: the workspace's one selection is written here and read by the engine.
        selectionStore.select(symbol)
        repository.wsManager.connect(symbol)
        startSelectedCoinEvaluation(symbol)
        calibrateSelectedCoin(symbol)
    }

    /** Picks the row to show for [symbol] from the screened, active or reference lists. */
    private fun resolveSelectableCoin(
        state: AlphaPulseUiState,
        symbol: String,
    ): ScreenedCoin? =
        state.screenedCoins.firstOrNull { it.symbol == symbol }
            ?: state.allActiveCoins.firstOrNull { it.symbol == symbol }
            ?: ReferenceCoins.find(symbol)

    /**
     * Supersedes any evaluation still running for the previous symbol and starts a fresh
     * cycle for [symbol]. The selected coin stays marked "evaluating" until the run ends;
     * a failure is shown on screen and never crashes the app.
     */
    private fun startSelectedCoinEvaluation(symbol: String) {
        evaluationJob?.cancel()
        startAssetCycle(immediate = false)
        evaluationJob =
            viewModelScope.launch {
                try {
                    evaluateSelectedAsset()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Evaluation job failed for $symbol: ${e.message}")
                    updateIfStillSelected(symbol) {
                        it.copy(evaluationError = e.message ?: e.javaClass.simpleName)
                    }
                } finally {
                    updateIfStillSelected(symbol) { it.copy(isEvaluating = false) }
                }
            }
    }

    /** Applies [transform] only while [symbol] is still the selected coin. */
    private fun updateIfStillSelected(
        symbol: String,
        transform: (AlphaPulseUiState) -> AlphaPulseUiState,
    ) {
        _uiState.update { current ->
            if (current.selectedSymbol == symbol) transform(current) else current
        }
    }

    /**
     * Start the §20 30-day calibration for the selected asset.
     *
     * Runs off the evaluation cycle: the loop must not wait for a month of
     * history to be fetched. When it finishes, the reference-horizon weights are
     * applied to the live state, so the ensemble immediately trades this coin's
     * measured split instead of the generic mount split. A selection that changes
     * mid-run cancels the old calibration rather than letting it overwrite the
     * new coin's weights.
     */
    private fun calibrateSelectedCoin(symbol: String) {
        calibrationJob?.cancel()
        val ready = ModelDownloadStore.readyModelIds()
        if (EnsembleWeighting.mountedExtraIds(ready).isEmpty()) return

        calibrationJob =
            viewModelScope.launch {
                val report =
                    runCatching { repository.calibrateCoin(symbol, ready) }
                        .onFailure { Log.w(TAG, "Calibration failed for $symbol: ${it.message}") }
                        .getOrNull()
                        ?: return@launch
                if (_uiState.value.selectedSymbol != symbol) return@launch

                val calibrated = report.weightsFor(CALIBRATION_REFERENCE_HORIZON) ?: return@launch
                _uiState.update {
                    it.copy(
                        modelState = calibrated,
                        snackbarMessage =
                            "$symbol recalibrated over ${report.windowDays} days — " +
                                "ensemble weights updated",
                    )
                }
            }
    }

    fun toggleUnder10Only(enabled: Boolean) {
        _uiState.update { it.withUniverseSwitches(under10Only = enabled) }
        keepSelectionVisible()
    }

    /** Re-selects the first visible coin when the current selection is no longer listed. */
    private fun keepSelectionVisible() {
        val visible = getFilteredCoins()
        if (visible.isNotEmpty() && visible.none { it.symbol == _uiState.value.selectedSymbol }) {
            selectCoin(visible.first().symbol)
        }
    }

    /** Manual trigger: run the same shadow-train + hot-swap pass the 00:00 worker runs. */
    fun runBackgroundTrainingNow() {
        viewModelScope.launch {
            val swapped = AdaptiveRuntime.runNightlyTraining()
            _uiState.update {
                it.copy(
                    snackbarMessage =
                        if (swapped) {
                            "Background training complete — models hot-swapped"
                        } else {
                            "Background training skipped — live models kept"
                        },
                )
            }
        }
    }

    fun toggleShowAllUniverse(enabled: Boolean) {
        _uiState.update { it.withUniverseSwitches(showAllActive = enabled) }
        if (enabled && _uiState.value.allActiveCoins.isEmpty()) refreshActiveUniverseInBackground()
        keepSelectionVisible()
    }

    fun setHorizonFilter(filter: String) {
        _uiState.update {
            it.copy(
                horizonFilter =
                    org.daemonlogic.scry.ui.model
                        .normalizeUiHorizonFilter(filter),
            )
        }
    }

    private fun startAssetCycle(immediate: Boolean = true) {
        assetCycleJob?.cancel()
        // C-77: the cycle body is registered with the process-wide engine, so the
        // foreground service's tick and this loop drive the same single-flight cycle.
        // The body closes over this view model, so `onCleared` hands it back rather
        // than leaving the engine to tick a destroyed screen's state.
        BackgroundEvaluationEngine.register { evaluateSelectedAsset() }
        assetCycleJob =
            viewModelScope.launch {
                if (immediate) {
                    BackgroundEvaluationEngine.tick()
                }
                while (isActive) {
                    delay(10_000) // 10-second institutional evaluation cycle
                    BackgroundEvaluationEngine.tick()
                }
            }
    }

    /** One evaluation for the currently selected coin (see [startAssetCycle]). */
    private suspend fun evaluateSelectedAsset() {
        val symbol = _uiState.value.selectedSymbol
        if (symbol.isBlank()) return
        try {
            val currentModel = _uiState.value.modelState
            val result =
                repository.executeAssetEvaluation(
                    symbol = symbol,
                    modelState = currentModel,
                    activeExtraModels = ModelDownloadStore.readyModelIds(),
                )
            _uiState.update { state ->
                // C-38: the evaluation describes the coin it was started for. If the user
                // has moved on, its prices and forecast are dropped rather than written
                // under the new selection.
                if (!state.acceptsEvaluation(symbol)) {
                    state
                } else {
                    state.copy(
                        spotPrice = result.spotPrice,
                        spotChange = result.spotChange,
                        high24h = result.high24h,
                        low24h = result.low24h,
                        rsi = result.rsi,
                        macdSignal = result.macdSignal,
                        markovRegime = result.markovRegime,
                        netImbalanceUsdt = result.netImbalanceUsdt,
                        bidRatioPct = result.bidRatioPct,
                        heatmapSource = result.heatmapSource,
                        alphaPoc = result.alphaMetrics.poc,
                        alphaVah = result.alphaMetrics.vah,
                        alphaVal = result.alphaMetrics.valPrice,
                        forecastTargets = result.forecastTargets,
                        chartPoints = result.chartPoints,
                        executiveBrief = result.executiveBrief,
                        decision = result.decision,
                        screenerSignals = result.screenerSignals,
                        strategySignals = result.strategySignals,
                        painPathPrior = result.painPathPrior,
                        modelState = currentModel.copy(),
                        evaluationError = null,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Evaluation failed for $symbol: ${e.message}", e)
            updateIfStillSelected(symbol) {
                it.copy(evaluationError = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun clearLedger() {
        viewModelScope.launch {
            observedQuoteRowIds.clear()
            evaluationJob?.cancel()
            assetCycleJob?.cancel()
            val startMs = System.currentTimeMillis()
            try {
                withContext(Dispatchers.IO) {
                    repository.clearLedger()
                }
            } catch (e: CancellationException) {
                Log.w(TAG, "clearLedger cancelled after ${System.currentTimeMillis() - startMs}ms")
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not clear the ledger: ${e.message}")
            } finally {
                Log.d(TAG, "clearLedger finished in ${System.currentTimeMillis() - startMs}ms")
            }
            _uiState.update {
                it.withClearedPredictions().copy(snackbarMessage = "Prediction ledger cleared")
            }
            // Restore the live loop cancelled before the delete. A blank selection only
            // needs the background cycle; a selected coin also gets a fresh evaluation.
            restartLiveCycleAfterLedgerReset(
                selectedSymbol = _uiState.value.selectedSymbol,
                startSelectedEvaluation = ::startSelectedCoinEvaluation,
                startCycle = { startAssetCycle(immediate = false) },
            )
        }
    }

    /**
     * Records the first genuine Predict.fun quote observed for the bound pending row.
     *
     * Each row is attempted once. Live ticks for a row that was already saved or checked
     * return before touching the database.
     */
    fun recordObservedMarketQuote(
        predictionId: String,
        marketUpOdds: Double?,
        marketDownOdds: Double?,
    ) {
        if (predictionId.isBlank() || (marketUpOdds == null && marketDownOdds == null)) return
        if (!observedQuoteRowIds.add(predictionId)) return
        viewModelScope.launch {
            try {
                repository.recordObservedMarketQuote(predictionId, marketUpOdds, marketDownOdds)
            } catch (e: CancellationException) {
                observedQuoteRowIds.remove(predictionId)
                throw e
            } catch (e: Exception) {
                observedQuoteRowIds.remove(predictionId)
                Log.w(TAG, "Could not record observed market quote: ${e.message}")
            }
        }
    }

    fun showRefreshDialog(show: Boolean) {
        _uiState.update { it.copy(showRefreshDialog = show) }
    }

    fun confirmManualRefresh() {
        showRefreshDialog(false)
        exportAndShareAuditCsv()
        // A manual refresh is the user asking for a new screen, so it never short-circuits
        // on a fresh cache the way a resume does.
        bootPipeline(forceRefresh = true)
    }

    fun exportAndShareAuditCsv() {
        viewModelScope.launch {
            try {
                val csvContent = repository.exportAuditLedgerCsv()
                shareCsvFile(
                    fileName = "AlphaPulse_Audit_${System.currentTimeMillis()}.csv",
                    content = csvContent,
                    chooserTitle = "Export AlphaPulse Audit CSV",
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "Export ready in local storage") }
            }
        }
    }

    fun export4TabUniverseCsv() {
        viewModelScope.launch {
            try {
                // v1.1.3: the export respects both switches (ALL ACTIVE and <= $10 Only).
                shareCsvFile(
                    fileName = UNIVERSE_CSV_NAME,
                    content = universeCsv(getFilteredCoins()),
                    chooserTitle = "Export 4-Tab Universe Audit CSV",
                )
            } catch (e: Exception) {
                Log.w(TAG, "Universe CSV export failed: ${e.message}")
                _uiState.update { it.copy(snackbarMessage = "Export ready in local storage") }
            }
        }
    }

    fun exportPatternLedgerCsv() {
        viewModelScope.launch {
            try {
                // The pattern ledger is state the screen already holds; the price
                // predictions flow is a different table and has no `.value` to read.
                val content =
                    patternLedgerCsv(
                        entries = _uiState.value.patternLedger,
                        selectedSymbol = _uiState.value.selectedSymbol,
                    )
                shareCsvFile(
                    fileName = "AlphaPulse_Pattern_Ledger_${System.currentTimeMillis()}.csv",
                    content = content,
                    chooserTitle = "Export Pattern Ledger CSV",
                )
            } catch (e: Exception) {
                Log.w(TAG, "Pattern ledger export failed: ${e.message}")
                _uiState.update { it.copy(snackbarMessage = "Export ready in local storage") }
            }
        }
    }

    /**
     * Export the trade-decision ledger as CSV.
     *
     * The three ledgers share one action row, so each exports its own table rather
     * than pointing every `LEDGER` button at the price audit export.
     */
    fun exportDecisionLedgerCsv() {
        viewModelScope.launch {
            try {
                shareCsvFile(
                    fileName = "AlphaPulse_Trade_Decisions_${System.currentTimeMillis()}.csv",
                    content = decisionLedgerCsv(_uiState.value.decisionLedger),
                    chooserTitle = "Export Trade Decisions CSV",
                )
            } catch (e: Exception) {
                Log.w(TAG, "Decision ledger export failed: ${e.message}")
                _uiState.update { it.copy(snackbarMessage = "Export ready in local storage") }
            }
        }
    }

    /** Writes [content] to a cache file named [fileName] and opens the system share sheet. */
    private fun shareCsvFile(
        fileName: String,
        content: String,
        chooserTitle: String,
    ) {
        val context = getApplication<Application>().applicationContext
        val file = File(context.cacheDir, fileName)
        file.writeText(content)
        shareCachedFile(context, file, chooserTitle)
    }

    /** Shares an already written file through the app's FileProvider. */
    private fun shareCachedFile(
        context: Context,
        file: File,
        chooserTitle: String,
    ) {
        val uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        val chooser =
            Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        context.startActivity(chooser)
    }

    override fun onCleared() {
        super.onCleared()
        evaluationJob?.cancel()
        assetCycleJob?.cancel()
        chronosDownloadJob?.cancel()
        // C-77: the worker is this view model's body; a cleared screen must not leave
        // the service ticking it.
        BackgroundEvaluationEngine.unregister()
        repository.wsManager.stopStreaming()
    }

    /**
     * Stream a mountable TSFM artefact and mount it into the live ensemble.
     * Progress is published through [ModelDownloadStore.states].
     */
    fun downloadModel(modelId: String) {
        viewModelScope.launch {
            try {
                ModelDownloadStore.download(modelId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(snackbarMessage = "Model install failed: ${e.message ?: e}") }
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun getFilteredCoins(): List<ScreenedCoin> = _uiState.value.universeCandidates()
}
