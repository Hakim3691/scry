package org.daemonlogic.scry.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.model.ModelDownloadState

data class AlphaPulseUiState(
    val selectedSymbol: String = "",
    val under10Only: Boolean = false,
    val showAllActive: Boolean = true,
    val spotPrice: Double = 0.0,
    val screenedCoins: List<String> = emptyList(),
    val allActiveCoins: List<String> = emptyList(),
    val predictions: List<PredictionEntity> = emptyList(),
    val horizonFilter: String = "ALL",
    val modelDownloads: Map<String, ModelDownloadState> = emptyMap(),
    val chronosDownloadError: String? = null,
    val isEvaluating: Boolean = false,
    val evaluationError: String? = null,
)

class AlphaPulseViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(AlphaPulseUiState())
    val uiState: StateFlow<AlphaPulseUiState> = _uiState.asStateFlow()

    fun ensureBooted() {}

    fun selectCoin(symbol: String) {
        _uiState.value = _uiState.value.copy(selectedSymbol = symbol)
    }

    fun retryChronosDownload() {}

    fun toggleUnder10Only(value: Boolean) {
        _uiState.value = _uiState.value.copy(under10Only = value)
    }

    fun toggleShowAllUniverse(value: Boolean) {
        _uiState.value = _uiState.value.copy(showAllActive = value)
    }

    fun export4TabUniverseCsv() {}

    fun setHorizonFilter(filter: String) {
        _uiState.value = _uiState.value.copy(horizonFilter = filter)
    }

    fun clearLedger() {}

    fun exportAndShareAuditCsv() {}
}
