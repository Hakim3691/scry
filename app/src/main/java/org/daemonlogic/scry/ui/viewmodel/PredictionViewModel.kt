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
        _uiState.value = _uiState.value.copy(predictions = predictions)
    }

    fun setError(error: String?) {
        _uiState.value = _uiState.value.copy(error = error, isLoading = false)
    }
}
