package org.daemonlogic.scry.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.daemonlogic.scry.data.db.PredictionEntity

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
)

class PredictionViewModel() : ViewModel() {
    constructor(application: android.app.Application) : this()

    private val _uiState = MutableStateFlow(PredictionUiState())
    val uiState: StateFlow<PredictionUiState> = _uiState.asStateFlow()

    fun selectCoin(symbol: String) {
        _uiState.value = _uiState.value.copy(selectedSymbol = symbol, isLoading = true)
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
}
