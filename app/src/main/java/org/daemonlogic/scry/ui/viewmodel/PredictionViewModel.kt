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
import org.daemonlogic.scry.domain.validMarketOddsOrNull
import org.daemonlogic.scry.ui.model.SnapshotPillInput
import org.daemonlogic.scry.ui.model.SnapshotPillMapper
import org.daemonlogic.scry.ui.model.SnapshotPillUiState
import org.daemonlogic.scry.ui.model.isHorizonVisibleInUi
import org.daemonlogic.scry.ui.model.normalizeUiHorizonFilter
import kotlin.math.pow

/** User-entered Decision Strip inputs keyed by `symbol + horizon`. */
data class DecisionStripState(
    val upPct: Double = 0.0,
    val downPct: Double = 0.0,
    val stakeUsd: Double = 0.0,
    val feeRate: Double = 0.0,
    val priceToBeatOverride: Double? = null,
)

/** Live Predict.fun quotes older than this are not LIVE odds. */
const val PREDICT_MARKET_QUOTE_TTL_MS = 30_000L

/** A complete, round-bound Predict.fun quote. */
data class BoundMarketQuote(
    val roundId: String,
    val symbol: String,
    val horizon: String,
    val roundEndMs: Long,
    val fetchedAtEpochMs: Long,
    val upProb: Double,
    val downProb: Double,
) {
    fun ageMs(nowMs: Long): Long = nowMs - fetchedAtEpochMs

    fun isFresh(
        nowMs: Long,
        ttlMs: Long = PREDICT_MARKET_QUOTE_TTL_MS,
    ): Boolean = ageMs(nowMs) in 0 until ttlMs
}

/**
 * Returns the quote only when the state is connected, matches (asset, horizon, round),
 * and carries both valid sides. Missing sides are never completed for LIVE odds.
 */
fun PredictionUiState.boundMarketQuote(
    symbol: String,
    horizon: String,
    roundEndMs: Long,
): BoundMarketQuote? {
    if (!predictionMarketConnected) return null
    if (predictionMarketId.isBlank()) return null
    if (predictionMarketSymbol?.equals(symbol, ignoreCase = true) != true) return null
    if (!predictionMarketHorizon.equals(horizon, ignoreCase = true)) return null
    if (predictionMarketRoundEndMs != roundEndMs) return null
    val fetchedAt = predictionMarketFetchedAtEpochMs ?: return null
    val up = marketImpliedUpProb.validMarketOddsOrNull() ?: return null
    val down = marketImpliedDownProb.validMarketOddsOrNull() ?: return null
    return BoundMarketQuote(
        roundId = predictionMarketId,
        symbol = predictionMarketSymbol,
        horizon = predictionMarketHorizon,
        roundEndMs = roundEndMs,
        fetchedAtEpochMs = fetchedAt,
        upProb = up,
        downProb = down,
    )
}

/** Fresh Up/Down quote pair, or null/null when unbound, partial, or expired. */
fun PredictionUiState.freshBoundMarketOdds(
    symbol: String,
    horizon: String,
    roundEndMs: Long,
    nowMs: Long,
    ttlMs: Long = PREDICT_MARKET_QUOTE_TTL_MS,
): Pair<Double?, Double?> {
    val quote = boundMarketQuote(symbol, horizon, roundEndMs) ?: return null to null
    if (!quote.isFresh(nowMs, ttlMs)) return null to null
    return quote.upProb to quote.downProb
}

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
    /** Predict.fun series slug for logging/audit; bound with the round. */
    val predictionMarketSlug: String = "",
    /** Horizon bound with the round; part of the quote identity key. */
    val predictionMarketHorizon: String = "",
    /** Epoch millis when the live quote was fetched; drives TTL staleness. */
    val predictionMarketFetchedAtEpochMs: Long? = null,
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

    private val _snapshotPillUiState = MutableStateFlow(SnapshotPillUiState())
    val snapshotPillUiState: StateFlow<SnapshotPillUiState> = _snapshotPillUiState.asStateFlow()

    @Suppress("unused")
    private fun complementProbability(
        probability: Double,
        precision: Int?,
    ): Double {
        val places = (precision ?: 4).coerceAtLeast(0)
        val scale = 10.0.pow(places.toDouble())
        return kotlin.math.round((1.0 - probability) * scale) / scale
    }

    private fun logQuote(
        event: String,
        state: PredictionUiState,
        status: String? = state.predictionMarketStatus,
        yesAsk: Double? = null,
        noAsk: Double? = null,
        source: String = "lookup",
        ageMs: Long? = null,
        reason: String? = null,
    ) {
        Log.d(
            TAG,
            "PREDICT_QUOTE action=$event roundSlug=${state.predictionMarketSlug} " +
                "marketStatus=$status yesAsk=$yesAsk noAsk=$noAsk source=$source " +
                "ageMs=${ageMs ?: -1L} reason=${reason.orEmpty()}",
        )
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
        if (!sameBoundRound || boundState.predictionMarketHorizon != horizon) {
            // A quote from another round, coin, or horizon is not a valid last-known-good quote.
            clearPredictionMarket("round_changed")
            _uiState.value =
                _uiState.value.copy(
                    predictionMarketSymbol = symbol,
                    predictionMarketRoundEndMs = roundEndMs,
                    predictionMarketHorizon = horizon,
                    predictionMarketSlug = "",
                )
        }
        if (!client.isConfigured) {
            clearPredictionMarket("missing_api_key")
            _uiState.value =
                _uiState.value.copy(
                    predictionMarketSymbol = symbol,
                    predictionMarketRoundEndMs = roundEndMs,
                    predictionMarketHorizon = horizon,
                    predictionMarketStatus = "MISSING_API_KEY",
                )
            Log.w(TAG, "MISSING_API_KEY")
            return
        }
        if (symbol.isBlank() || roundEndMs <= 0L) {
            _uiState.value = _uiState.value.copy(predictionMarketStatus = "INVALID_PARAMS")
            logQuote("skip", _uiState.value, status = "INVALID_PARAMS", reason = "invalid_params")
            Log.w(TAG, "INVALID_PARAMS: symbol='$symbol' roundEndMs=$roundEndMs")
            return
        }
        resolveMarketJob =
            viewModelScope.launch {
                val lookup =
                    runCatching { client.resolveRoundResult(symbol, horizon, roundEndMs) }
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
                val round = (lookup as? SeriesLookupResult.Resolved)?.round
                if (round == null) {
                    clearPredictionMarket("no_round")
                    val result = lookup ?: client.lastRoundLookupResult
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
                            predictionMarketHorizon = horizon,
                            predictionMarketStatus = status,
                        )
                    logQuote("skip", _uiState.value, status = status, reason = "round_not_resolved")
                } else {
                    _uiState.value =
                        _uiState.value.copy(
                            predictionMarketSymbol = symbol,
                            predictionMarketRoundEndMs = roundEndMs,
                            predictionMarketHorizon = horizon,
                            predictionMarketSlug = round.slug,
                        )
                    logQuote("fetch", _uiState.value, status = "ROUND_RESOLVED", source = "rest", reason = "round_resolved")
                    bindPredictionMarket(round.marketId, chronosSpotUpProb, round.slug)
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
        roundSlug: String = "",
    ) {
        if (marketId.isBlank()) {
            clearPredictionMarket("blank_market_id")
            return
        }
        if (_uiState.value.predictionMarketId == marketId && predictionMarketJob?.isActive == true) {
            logQuote("skip", _uiState.value, source = "ws", reason = "already_bound")
            return
        }

        val client = predictFunClient
        predictionMarketJob?.cancel()
        predictionMarketJob = null
        val switchingMarket =
            _uiState.value.predictionMarketId.isNotBlank() &&
                _uiState.value.predictionMarketId != marketId
        _uiState.value =
            _uiState.value.copy(
                predictionMarketId = marketId,
                predictionMarketSlug = roundSlug.ifBlank { if (switchingMarket) "" else _uiState.value.predictionMarketSlug },
                // Retain the last good quote across reconnects of the same market to avoid flicker.
                marketImpliedUpProb = if (switchingMarket) null else _uiState.value.marketImpliedUpProb,
                marketImpliedDownProb = if (switchingMarket) null else _uiState.value.marketImpliedDownProb,
                predictionMarketFetchedAtEpochMs = if (switchingMarket) null else _uiState.value.predictionMarketFetchedAtEpochMs,
                predictionMarketConnected = false,
                predictionMarketStatus = if (switchingMarket) null else _uiState.value.predictionMarketStatus,
                marketStale = if (switchingMarket) false else _uiState.value.marketStale,
                isMarketStale = if (switchingMarket) false else _uiState.value.isMarketStale,
            )

        if (!client.isConfigured) {
            _uiState.value = _uiState.value.copy(predictionMarketStatus = "MISSING_API_KEY")
            logQuote("skip", _uiState.value, status = "MISSING_API_KEY", reason = "not_configured")
            return
        }

        client.connect(marketId, chronosSpotUpProb)
        predictionMarketJob =
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(predictionMarketStatus = "Connecting to Predict.fun")
                client.snapshot.collect { snapshot ->
                    val snapshotForMarket = snapshot?.takeIf { it.marketId == marketId }
                    val state = _uiState.value
                    val now = System.currentTimeMillis()
                    if (snapshot == null) {
                        logQuote("skip", state, status = "Stale", source = "ws", reason = "no_snapshot")
                        _uiState.value =
                            state.copy(
                                marketImpliedUpProb = null,
                                marketImpliedDownProb = null,
                                predictionMarketFetchedAtEpochMs = null,
                                predictionMarketConnected = false,
                                predictionMarketStatus = "Stale",
                                marketStale = true,
                                isMarketStale = true,
                            )
                        Log.d(TAG, "Predict.fun market quote stale")
                    } else if (snapshotForMarket == null) {
                        // A snapshot retained from another market is not a quote for this round.
                        logQuote("skip", state, source = "ws", reason = "other_market")
                        Log.d(TAG, "Ignoring retained quote for market ${snapshot.marketId} while bound to $marketId")
                    } else if (
                        snapshotForMarket.endsAtMs != null &&
                        state.predictionMarketRoundEndMs != null &&
                        kotlin.math.abs(snapshotForMarket.endsAtMs - state.predictionMarketRoundEndMs) >
                        PredictFunClient.ROUND_MATCH_TOLERANCE_MS
                    ) {
                        // The market id matched, but the quote's round end did not. Fail closed
                        // instead of showing a stale or skewed quote as live.
                        logQuote("skip", state, status = "Stale", source = "ws", reason = "round_mismatch")
                        _uiState.value =
                            state.copy(
                                marketImpliedUpProb = null,
                                marketImpliedDownProb = null,
                                predictionMarketFetchedAtEpochMs = null,
                                predictionMarketConnected = false,
                                predictionMarketStatus = "Stale",
                                marketStale = true,
                                isMarketStale = true,
                            )
                    } else {
                        val up =
                            (snapshotForMarket.upBestAsk ?: snapshotForMarket.marketImpliedUpProb)
                                .validMarketOddsOrNull()
                        val down =
                            (snapshotForMarket.downBestAsk ?: snapshotForMarket.marketImpliedDownProb)
                                .validMarketOddsOrNull()
                        val decimalPrecision = snapshotForMarket.decimalPrecision
                        val fetchedAt =
                            snapshotForMarket.updateTimestampMs.takeIf { it > 0L } ?: now
                        val ageMs = now - fetchedAt
                        val fresh = ageMs in 0 until PREDICT_MARKET_QUOTE_TTL_MS
                        val complete = up != null && down != null
                        if (complete && fresh) {
                            logQuote(
                                "fetch",
                                state,
                                status = snapshotForMarket.status ?: "Live",
                                yesAsk = up,
                                noAsk = down,
                                source = "ws",
                                ageMs = ageMs,
                                reason = "quote_bound precision=${decimalPrecision ?: -1}",
                            )
                            _uiState.value =
                                state.copy(
                                    marketImpliedUpProb = up,
                                    marketImpliedDownProb = down,
                                    predictionMarketFetchedAtEpochMs = fetchedAt,
                                    predictionMarketConnected = true,
                                    predictionMarketStatus = snapshotForMarket.status ?: "Live",
                                    marketStale = false,
                                    isMarketStale = false,
                                )
                        } else {
                            val missingSide =
                                when {
                                    up == null && down == null -> "missing_yes_and_no_ask"
                                    up == null -> "missing_yes_ask"
                                    down == null -> "missing_no_ask"
                                    else -> "unknown"
                                }
                            val reason =
                                if (!fresh) {
                                    "stale_quote ageMs=$ageMs ttlMs=$PREDICT_MARKET_QUOTE_TTL_MS"
                                } else {
                                    "partial_quote $missingSide upBestAsk=${snapshotForMarket.upBestAsk} " +
                                        "downBestAsk=${snapshotForMarket.downBestAsk} " +
                                        "upMid=${snapshotForMarket.marketImpliedUpProb} " +
                                        "downMid=${snapshotForMarket.marketImpliedDownProb}"
                                }
                            val status = if (!fresh) "Stale" else "PARTIAL_QUOTE"
                            logQuote(
                                "skip",
                                state,
                                status = status,
                                yesAsk = snapshotForMarket.upBestAsk,
                                noAsk = snapshotForMarket.downBestAsk,
                                source = "ws",
                                ageMs = ageMs,
                                reason = reason,
                            )
                            _uiState.value =
                                state.copy(
                                    marketImpliedUpProb = null,
                                    marketImpliedDownProb = null,
                                    predictionMarketFetchedAtEpochMs = null,
                                    predictionMarketConnected = false,
                                    predictionMarketStatus = status,
                                    marketStale = !fresh,
                                    isMarketStale = !fresh,
                                )
                        }
                    }
                }
            }
    }

    /** Drop the market quote, for example when the round changes or the screen closes. */
    fun clearPredictionMarket(reason: String? = null) {
        val previous = _uiState.value
        if (reason != null) {
            logQuote("skip", previous, source = "lookup", reason = reason)
        }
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
                predictionMarketSlug = "",
                predictionMarketHorizon = "",
                predictionMarketFetchedAtEpochMs = null,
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
        // Clear stale pill bindings before the coin switch changes the selected rows.
        clearSnapshotPill()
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
                predictionMarketSlug = "",
                predictionMarketHorizon = "",
                predictionMarketFetchedAtEpochMs = null,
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
        // UI-only filter guard: a persisted 1m/30m selection falls back to ALL.
        _uiState.value = _uiState.value.copy(horizonFilter = normalizeUiHorizonFilter(filter))
    }

    fun setPredictions(predictions: List<PredictionEntity>) {
        // Filter to the active symbol + UI-visible horizon so counters never mix assets
        // and match the rows actually shown. Stored 1m/30m rows remain in `predictions`.
        val activeSymbol = _uiState.value.selectedSymbol
        val horizonFilter = normalizeUiHorizonFilter(_uiState.value.horizonFilter)
        val scoped =
            predictions.filter { row ->
                (activeSymbol.isBlank() || row.symbol.equals(activeSymbol, ignoreCase = true)) &&
                    isHorizonVisibleInUi(row.horizonId, horizonFilter)
            }
        val settled = scoped.count { it.settled }
        val pending = scoped.count { !it.settled }
        val upDownResult = UpDownHitRate.calculate(scoped)
        _uiState.value =
            _uiState.value.copy(
                horizonFilter = horizonFilter,
                predictions = predictions,
                settledCount = settled,
                pendingCount = pending,
                upDownHitCount = upDownResult.hits,
                upDownTotal = upDownResult.total,
                upDownHitRate = upDownResult.rate,
            )
    }

    /** Recomputes the Round Snapshot pills through the pure mapper. */
    fun updateSnapshotPill(input: SnapshotPillInput) {
        _snapshotPillUiState.value = SnapshotPillMapper.map(input)
    }

    /** Clears stale pill bindings on coin switch, reset, and return to live. */
    fun clearSnapshotPill() {
        _snapshotPillUiState.value = SnapshotPillUiState()
    }

    fun setError(error: String?) {
        _uiState.value = _uiState.value.copy(error = error, isLoading = false)
    }

    fun setLoading(loading: Boolean) {
        _uiState.value = _uiState.value.copy(isLoading = loading)
    }

    fun clearPredictions() {
        // Reset must clear stale pill bindings before the ledger empties.
        clearSnapshotPill()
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
