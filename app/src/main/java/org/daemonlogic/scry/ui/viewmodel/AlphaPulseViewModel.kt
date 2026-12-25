package org.daemonlogic.scry.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.daemonlogic.scry.data.db.ActiveCoinsEntity
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.db.CoinUniverseMetaEntity
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.model.ModelDownloadState
import org.daemonlogic.scry.data.network.BinanceSpotCoins
import androidx.room.withTransaction

data class AlphaPulseUiState(
    val selectedSymbol: String = "",
    val selectionToken: Long = 0L,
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

    private var bootStarted = false

    /** Starts the screening pipeline once, the first time the AlphaPulse surface is shown. */
    fun ensureBooted() {
        if (bootStarted) return
        bootStarted = true
        loadActiveCoins()
    }

    /**
     * Populates the coin dropdown with every non-dead (TRADING) Binance spot
     * coin. Cached in Room and refreshed at most once per day (TTL 24h); a
     * failed fetch leaves the previous (cached) list untouched.
     */
    fun loadActiveCoins(force: Boolean = false) {
        viewModelScope.launch {
            val context = getApplication<Application>().applicationContext
            val db = AppDatabase.getDatabase(context)
            // Load cached coins from Room immediately (fast, offline-capable).
            val cached = withContext(Dispatchers.IO) {
                db.activeCoinsDao().getAll().map { it.symbol }
            }
            val meta = withContext(Dispatchers.IO) {
                db.coinUniverseMetaDao().get()
            }
            val now = System.currentTimeMillis()
            val valid = meta != null &&
                meta.schemaVersion == COIN_UNIVERSE_SCHEMA_VERSION &&
                (now - meta.fetchedAtMs) in 0L..COIN_UNIVERSE_TTL_MS

            if (cached.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(allActiveCoins = cached.sorted())
            }
            // Use cache when still valid and not forced.
            if (cached.isNotEmpty() && !force && valid) return@launch

            // Refresh from network (at most once per day).
            val coins = runCatching { BinanceSpotCoins.fetch() }.getOrNull().orEmpty()
            if (coins.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(allActiveCoins = coins)
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        db.activeCoinsDao().replaceAll(
                            coins.map { ActiveCoinsEntity(symbol = it, lastPrice = 0.0) },
                        )
                        db.coinUniverseMetaDao().upsert(
                            CoinUniverseMetaEntity(
                                fetchedAtMs = System.currentTimeMillis(),
                                ttlMs = COIN_UNIVERSE_TTL_MS,
                                schemaVersion = COIN_UNIVERSE_SCHEMA_VERSION,
                            ),
                        )
                    }
                }
            } else if (cached.isNotEmpty()) {
                // Network failed: keep showing cached list.
                _uiState.value = _uiState.value.copy(allActiveCoins = cached.sorted())
            }
        }
    }

    /** Alias for [loadActiveCoins]. */
    fun refreshActiveUniverseInBackground() = loadActiveCoins()

    /** Alias returning the fetched list (forces a refresh). */
    suspend fun loadActiveUniverse(): List<String> {
        val coins = runCatching { BinanceSpotCoins.fetch() }.getOrNull().orEmpty()
        if (coins.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(allActiveCoins = coins)
            val context = getApplication<Application>().applicationContext
            val db = AppDatabase.getDatabase(context)
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    db.activeCoinsDao().replaceAll(
                        coins.map { ActiveCoinsEntity(symbol = it, lastPrice = 0.0) },
                    )
                    db.coinUniverseMetaDao().upsert(
                        CoinUniverseMetaEntity(
                            fetchedAtMs = System.currentTimeMillis(),
                            ttlMs = COIN_UNIVERSE_TTL_MS,
                            schemaVersion = COIN_UNIVERSE_SCHEMA_VERSION,
                        ),
                    )
                }
            }
        }
        return coins
    }

    fun selectCoin(symbol: String) {
        _uiState.value =
            _uiState.value.copy(
                selectedSymbol = symbol,
                selectionToken = _uiState.value.selectionToken + 1L,
                isEvaluating = true,
                evaluationError = null,
            )
        // Apply the selection and clear the evaluating flag.
        _uiState.value = _uiState.value.copy(isEvaluating = false)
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

private const val COIN_UNIVERSE_SCHEMA_VERSION = 1
private const val COIN_UNIVERSE_TTL_MS = 24L * 60L * 60L * 1000L