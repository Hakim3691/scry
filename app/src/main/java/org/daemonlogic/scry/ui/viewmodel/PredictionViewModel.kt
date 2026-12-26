package org.daemonlogic.scry.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.daemonlogic.scry.data.db.PredictionEntity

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
    val chronosDownloadError: String? = null,
    val modelDownloadReady: Boolean = false,
    val pUp: Double = 0.0,
    val pDown: Double = 0.0,
    val netEdge: Double = 0.0,
    val gateReason: String = "",
    val decisionStripStates: Map<String, DecisionStripState> = emptyMap(),
)

class PredictionViewModel() : ViewModel() {
    constructor(application: android.app.Application) : this()

    private val _uiState = MutableStateFlow(PredictionUiState())
    val uiState: StateFlow<PredictionUiState> = _uiState.asStateFlow()

    fun selectCoin(symbol: String) {
        // Reset Decision Strip state on coin switch to prevent cross-coin leakage.
        // State is keyed by symbol + horizon.
        _uiState.value =
            _uiState.value.copy(
                selectedSymbol = symbol,
                isLoading = true,
                decisionStripStates = emptyMap(),
            )
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    fun setHorizonFilter(filter: String) {
        _uiState.value = _uiState.value.copy(horizonFilter = filter)
    }

    fun setPredictions(predictions: List<PredictionEntity>) {
        val settled = predictions.count { it.settled }
        val pending = predictions.count { !it.settled }
        _uiState.value =
            _uiState.value.copy(
                predictions = predictions,
                settledCount = settled,
                pendingCount = pending,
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
                settledCount = 0,
                pendingCount = 0,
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
