package org.daemonlogic.scry.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.PredictFunClient
import org.daemonlogic.scry.data.network.SeriesLookupResult
import org.daemonlogic.scry.di.ServiceLocator
import org.daemonlogic.scry.domain.UpDownHitRate
import kotlin.math.pow

/** User-entered Decision Strip inputs keyed by `symbol + horizon`. */
data class DecisionStripState(
    val upPct: Double = 0.0,
    val downPct: Double = 0.0,
    val stakeUsd: Double = 0.0,
    val feeRate: Double = 0.0,
    val priceToBeatOverride: Double? = null,
)

/**
 * View model for the PRICE PREDICTION results screen.
 *
 * Spec Ref: Scry PRD - PredictionViewModel.
 */
data class PredictionUiState(
    val selectedSymbol: String = "",
    val predictions: List<PredictionEntity> = emptyList(),
    val horizonFilter: String = "ALL",
    val isLoading: Boolean = false,
    val error: String? = null,
    val showSettled: Boolean = false,
    val settledCount: Int = 0,
    val pendingCount: Int = 0,
    /** Up/Down (directional) hit counts for the Up/Down decision panel. */
    val upDownHitCount: Int = 0,
    val upDownTotal: Int = 0,
    val upDownHitRate: Double = 0.0,
    val chronosDownloadError: String? = null,
    val modelDownloadReady: Boolean = false,
    val pUp: Double = 0.0,
    val pDown: Double = 0.0,
    val netEdge: Double = 0.0,
    val gateReason: String = "",
    val decisionStripStates: Map<String, DecisionStripState> = emptyMap(),
    /** Predict.fun Up probability for the bound round, when a quote has arrived. */
    val marketImpliedUpProb: Double? = null,
    val marketImpliedDownProb: Double? = null,
    val predictionMarketId: String = "",
    val predictionMarketSymbol: String? = null,
    val predictionMarketRoundEndMs: Long? = null,
    val predictionMarketConnected: Boolean = false,
    val predictionMarketStatus: String? = null,
    /** True when the last Predict.fun quote is stale (no fresh snapshot). */
    val marketStale: Boolean = false,
    val isMarketStale: Boolean = false,
)

/** Log tag for prediction-market diagnostics. */
private const val TAG = "PredictionViewModel"

class PredictionViewModel(
    private val predictFun: PredictFunClient? = null,
) : ViewModel() {
    constructor(application: android.app.Application) : this()

    private val _uiState = MutableStateFlow(PredictionUiState())
    val uiState: StateFlow<PredictionUiState> = _uiState.asStateFlow()

    private fun complementProbability(
        probability: Double,
        precision: Int?,
    ): Double {
        val places = (precision ?: 4).coerceAtLeast(0)
        val scale = 10.0.pow(places.toDouble())
        return kotlin.math.round((1.0 - probability) * scale) / scale
    }

    private var predictionMarketJob: Job? = null
    private var resolveMarketJob: Job? = null

    private val predictFunClient: PredictFunClient
        get() = predictFun ?: ServiceLocator.predictFun

    /**
     * Resolve the Predict.fun market of [symbol]'s round that ends at [roundEndMs], then
     * bind its quote. The market id comes from the series rounds endpoint, never from a
     * built-up key. Shows a status line when the series has no such round.
     */
    fun bindPredictionRound(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
        chronosSpotUpProb: Double,
    ) {
        val client = predictFunClient
        resolveMarketJob?.cancel()
        val boundState = _uiState.value
        val sameBoundRound =
            boundState.predictionMarketSymbol?.equals(symbol, ignoreCase = true) == true &&
                boundState.predictionMarketRoundEndMs == roundEndMs
        if (!sameBoundRound) {
            // A quote from another round or coin is not a valid last-known-good quote.
            clearPredictionMarket()
            _uiState.value =
                _uiState.value.copy(
                    predictionMarketSymbol = symbol,
                    predictionMarketRoundEndMs = roundEndMs,
                )
        }
        if (!client.isConfigured) {
            clearPredictionMarket()
            _uiState.value =
                _uiState.value.copy(
                    predictionMarketSymbol = symbol,
                    predictionMarketRoundEndMs = roundEndMs,
                    predictionMarketStatus = "MISSING_API_KEY",
                )
            Log.w(TAG, "MISSING_API_KEY")
            return
        }
        if (symbol.isBlank() || roundEndMs <= 0L) {
            _uiState.value = _uiState.value.copy(predictionMarketStatus = "INVALID_PARAMS")
            Log.w(TAG, "INVALID_PARAMS: symbol='$symbol' roundEndMs=$roundEndMs")
            return
        }
        resolveMarketJob =
            viewModelScope.launch {
                val round =
                    runCatching { client.resolveRoundMatch(symbol, horizon, roundEndMs) }
                        .onFailure { error ->
                            val message = error.message.orEmpty()
                            val status =
                                if (message.contains("HTTP 401") || message.contains("HTTP 403")) {
                                    "AUTH_ERROR"
                                } else if (message.contains("HTTP")) {
                                    "FETCH_ERROR"
                                } else {
                                    "Predict.fun: ${message.ifBlank { "lookup failed" }}"
                                }
                            _uiState.value =
                                _uiState.value.copy(predictionMarketStatus = status)
                        }.getOrNull()
                if (round == null) {
                    clearPredictionMarket()
                    val result = client.lastRoundLookupResult
                    val status =
                        when (result) {
                            is SeriesLookupResult.MissingApiKey -> "MISSING_API_KEY"
                            is SeriesLookupResult.AuthError -> "AUTH_ERROR"
                            is SeriesLookupResult.FetchError -> "FETCH_ERROR"
                            is SeriesLookupResult.UnsupportedAsset -> "Predict.fun: unsupported asset"
                            is SeriesLookupResult.UnsupportedHorizon -> "Unsupported timeframe"
                            is SeriesLookupResult.NoActiveRound -> "Predict.fun: no active round"
                            is SeriesLookupResult.InvalidParams -> "INVALID_PARAMS"
                            else ->
                                if (client.isConfigured) "Predict.fun round not found" else null
                        }
                    _uiState.value =
                        _uiState.value.copy(
                            predictionMarketSymbol = symbol,
                            predictionMarketRoundEndMs = roundEndMs,
                            predictionMarketStatus = status,
                        )
                } else {
                    bindPredictionMarket(round.marketId, chronosSpotUpProb)
                }
            }
    }

    /**
     * Bind the Predict.fun quote of [marketId] so the screen can compare the market
     * Up probability with Chronos-3's Spot Up probability. A market switch reconnects;
     * a repeat call for the same market does nothing.
     */
    fun bindPredictionMarket(
        marketId: String,
        chronosSpotUpProb: Double,
    ) {
        if (marketId.isBlank()) {
            clearPredictionMarket()
            return
        }
        if (_uiState.value.predictionMarketId == marketId && predictionMarketJob?.isActive == true) return

        val client = predictFunClient
        predictionMarketJob?.cancel()
        predictionMarketJob = null
        val switchingMarket =
            _uiState.value.predictionMarketId.isNotBlank() &&
                _uiState.value.predictionMarketId != marketId
        _uiState.value =
            _uiState.value.copy(
                predictionMarketId = marketId,
                // Retain the last good quote across reconnects of the same market to avoid flicker.
                marketImpliedUpProb = if (switchingMarket) null else _uiState.value.marketImpliedUpProb,
                marketImpliedDownProb = if (switchingMarket) null else _uiState.value.marketImpliedDownProb,
                predictionMarketConnected = false,
                predictionMarketStatus = if (switchingMarket) null else _uiState.value.predictionMarketStatus,
                marketStale = if (switchingMarket) false else _uiState.value.marketStale,
                isMarketStale = if (switchingMarket) false else _uiState.value.isMarketStale,
            )

        if (!client.isConfigured) {
            _uiState.value = _uiState.value.copy(predictionMarketStatus = "MISSING_API_KEY")
            return
        }

        client.connect(marketId, chronosSpotUpProb)
        predictionMarketJob =
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(predictionMarketStatus = "Connecting to Predict.fun")
                client.snapshot.collect { snapshot ->
                    val snapshotForMarket = snapshot?.takeIf { it.marketId == marketId }
                    if (snapshot == null) {
                        // Retain the last good quote; do not blank the Market strip.
                        _uiState.value =
                            _uiState.value.copy(
                                predictionMarketConnected = false,
                                // Surface stale market status in diagnostics.
                                predictionMarketStatus = "Stale",
                                marketStale = true,
                                isMarketStale = true,
                            )
                        Log.d(TAG, "Predict.fun market quote stale")
                    } else if (snapshotForMarket == null) {
                        // A snapshot retained from another market is not a quote for this round.
                        Log.d(TAG, "Ignoring retained quote for market ${snapshot.marketId} while bound to $marketId")
                    } else {
                        _uiState.value =
                            _uiState.value.copy(
                                marketImpliedUpProb =
                                    snapshotForMarket.upBestAsk ?: snapshotForMarket.marketImpliedUpProb,
                                marketImpliedDownProb =
                                    snapshotForMarket.downBestAsk
                                        ?: snapshotForMarket.marketImpliedDownProb
                                        ?: (
                                            snapshotForMarket.upBestAsk?.let {
                                                complementProbability(it, snapshotForMarket.decimalPrecision)
                                            }
                                                ?: complementProbability(
                                                    snapshotForMarket.marketImpliedUpProb,
                                                    snapshotForMarket.decimalPrecision,
                                                )
                                        ),
                                predictionMarketConnected = true,
                                predictionMarketStatus = snapshotForMarket.status ?: "Live",
                                marketStale = false,
                                isMarketStale = false,
                            )
                    }
                }
            }
    }

    /** Drop the market quote, for example when the round changes or the screen closes. */
    fun clearPredictionMarket() {
        resolveMarketJob?.cancel()
        resolveMarketJob = null
        predictionMarketJob?.cancel()
        predictionMarketJob = null
        predictFunClient.disconnect()
        _uiState.value =
            _uiState.value.copy(
                predictionMarketId = "",
                predictionMarketSymbol = null,
                predictionMarketRoundEndMs = null,
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
                predictionMarketConnected = false,
                predictionMarketStatus = null,
                marketStale = false,
                isMarketStale = false,
            )
    }

    override fun onCleared() {
        predictFunClient.disconnect()
        super.onCleared()
    }

    fun selectCoin(symbol: String) {
        // Reset Decision Strip state on coin switch to prevent cross-coin leakage.
        // State is keyed by symbol + horizon.
        _uiState.value =
            _uiState.value.copy(
                selectedSymbol = symbol,
                predictions = emptyList(),
                horizonFilter = "ALL",
                isLoading = true,
                error = null,
                showSettled = false,
                settledCount = 0,
                pendingCount = 0,
                upDownHitCount = 0,
                upDownTotal = 0,
                upDownHitRate = 0.0,
                decisionStripStates = emptyMap(),
                // The market quote belongs to the old coin's round.
                predictionMarketId = "",
                predictionMarketSymbol = null,
                predictionMarketRoundEndMs = null,
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
                predictionMarketConnected = false,
                predictionMarketStatus = null,
                marketStale = false,
                isMarketStale = false,
            )
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    fun setHorizonFilter(filter: String) {
        _uiState.value = _uiState.value.copy(horizonFilter = filter)
    }

    fun setPredictions(predictions: List<PredictionEntity>) {
        // Filter to the active symbol + horizon so counters never mix assets.
        val activeSymbol = _uiState.value.selectedSymbol
        val horizonFilter = _uiState.value.horizonFilter
        val scoped =
            predictions.filter { row ->
                (activeSymbol.isBlank() || row.symbol.equals(activeSymbol, ignoreCase = true)) &&
                    (horizonFilter == "ALL" || row.horizonId == horizonFilter)
            }
        val settled = scoped.count { it.settled }
        val pending = scoped.count { !it.settled }
        val upDownResult = UpDownHitRate.calculate(scoped)
        _uiState.value =
            _uiState.value.copy(
                predictions = predictions,
                settledCount = settled,
                pendingCount = pending,
                upDownHitCount = upDownResult.hits,
                upDownTotal = upDownResult.total,
                upDownHitRate = upDownResult.rate,
            )
    }

    fun setError(error: String?) {
        _uiState.value = _uiState.value.copy(error = error, isLoading = false)
    }

    fun setLoading(loading: Boolean) {
        _uiState.value = _uiState.value.copy(isLoading = loading)
    }

    fun clearPredictions() {
        _uiState.value =
            _uiState.value.copy(
                predictions = emptyList(),
                horizonFilter = "ALL",
                error = null,
                showSettled = false,
                settledCount = 0,
                pendingCount = 0,
                upDownHitCount = 0,
                upDownTotal = 0,
                upDownHitRate = 0.0,
            )
    }

    fun setShowSettled(show: Boolean) {
        _uiState.value = _uiState.value.copy(showSettled = show)
    }

    fun toggleShowSettled() {
        _uiState.value = _uiState.value.copy(showSettled = !_uiState.value.showSettled)
    }

    fun clearLedger() {
        clearPredictions()
    }

    fun setChronosDownloadError(error: String?) {
        _uiState.value = _uiState.value.copy(chronosDownloadError = error)
    }

    fun setModelDownloadReady(ready: Boolean) {
        _uiState.value = _uiState.value.copy(modelDownloadReady = ready)
    }

    fun setProbabilityTelemetry(
        pUp: Double,
        pDown: Double,
        netEdge: Double,
        gateReason: String,
    ) {
        _uiState.value =
            _uiState.value.copy(
                pUp = pUp,
                pDown = pDown,
                netEdge = netEdge,
                gateReason = gateReason,
            )
    }

    /** Key for Decision Strip state: symbol + horizon. */
    fun decisionStripKey(
        symbol: String,
        horizon: String,
    ): String = symbol + horizon

    fun decisionStripState(
        symbol: String,
        horizon: String,
    ): DecisionStripState = _uiState.value.decisionStripStates[decisionStripKey(symbol, horizon)] ?: DecisionStripState()

    fun decisionStripStateFor(
        symbol: String,
        horizon: String,
    ): DecisionStripState = decisionStripState(symbol, horizon)

    fun getDecisionStripState(
        symbol: String,
        horizon: String,
    ): DecisionStripState = decisionStripState(symbol, horizon)

    fun updateDecisionStripState(
        symbol: String,
        horizon: String,
        state: DecisionStripState,
    ) {
        val key = decisionStripKey(symbol, horizon)
        _uiState.value =
            _uiState.value.copy(
                decisionStripStates = _uiState.value.decisionStripStates + (key to state),
            )
    }
}
