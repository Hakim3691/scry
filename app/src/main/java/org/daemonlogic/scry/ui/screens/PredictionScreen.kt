package org.daemonlogic.scry.ui.screens

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.BscChainlinkClient
import org.daemonlogic.scry.di.ServiceLocator
import org.daemonlogic.scry.domain.AlignedPrediction
import org.daemonlogic.scry.domain.AlignedSpotState
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.SpotTickGuard
import org.daemonlogic.scry.domain.UpDownHitRate
import org.daemonlogic.scry.domain.alignPredictionToSpot
import org.daemonlogic.scry.domain.alignment.AssetOracleRegistry
import org.daemonlogic.scry.domain.freezeReferenceMs
import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.CoinDropdown
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.HeaderStrip
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.daemonlogic.scry.ui.components.SpotPredictionOverlayChart
import org.daemonlogic.scry.ui.components.resolveCrosshairPrediction
import org.daemonlogic.scry.ui.model.ScryUiState
import org.daemonlogic.scry.ui.model.SnapshotPillInput
import org.daemonlogic.scry.ui.model.SnapshotPillMapper
import org.daemonlogic.scry.ui.model.SnapshotPillUiState
import org.daemonlogic.scry.ui.model.isHorizonVisibleInUi
import org.daemonlogic.scry.ui.model.normalizeUiHorizonFilter
import org.daemonlogic.scry.ui.model.rowBindingLabel
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.theme.OutlineVariant
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerHigh
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel
import org.daemonlogic.scry.ui.viewmodel.PredictionUiState
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel
import org.daemonlogic.scry.ui.viewmodel.freshBoundMarketOdds

private const val PREDICTION_TAG = "PredictionScreen"

/**
 * Results tab for a selected coin: the AlphaPulse PRICE PREDICTION ledger card
 * with the five horizons, live countdowns, settlement ledger and SGD learning
 * action. The asset pill in the header returns to the coin selector.
 *
 * Spec Ref: Scry PRD Feature 3 (Results Tab, Horizons & Settlement Ledger).
 */
@Composable
fun PredictionScreen(
    viewModel: AlphaPulseViewModel? = null,
    alphaPulseViewModel: AlphaPulseViewModel? = viewModel,
    predictionViewModel: PredictionViewModel? = null,
    onChangeCoin: () -> Unit = {},
) {
    val vm = alphaPulseViewModel ?: viewModel
    val uiState by (
        vm?.uiState?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(null) }
    )
    val predictionUiState by (
        predictionViewModel?.uiState?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(PredictionUiState()) }
    )
    val snapshotPillUiState by (
        predictionViewModel?.snapshotPillUiState?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(SnapshotPillUiState()) }
    )
    val selectedSymbol = predictionUiState.selectedSymbol
    val baseSymbol = if (selectedSymbol.isBlank()) "\u2014" else ReferenceCoins.baseSymbol(selectedSymbol)
    val predictions = predictionUiState.predictions
    val horizonFilter = normalizeUiHorizonFilter(predictionUiState.horizonFilter)
    // UI-only horizon filtering: 1m and 30m stay stored and engine-evaluated, but are
    // hidden from the ALL view and the chip strip. Counters and Cone use the same rows.
    val rows =
        remember(predictions, horizonFilter, selectedSymbol) {
            predictions
                .filter { it.symbol.equals(selectedSymbol, ignoreCase = true) }
                .filter { isHorizonVisibleInUi(it.horizonId, horizonFilter) }
        }

    val context = LocalContext.current
    val binanceClient = remember(context) { ServiceLocator.graph(context).client }
    // Spot comes from the REST polling loop below; the duplicate ticker WebSocket is
    // removed so only the repository's stream owns a socket.
    var spotPrice by remember { mutableStateOf(uiState?.spotPrice ?: 0.0) }
    var spotPrices by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var spotSeries by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }
    val spotTickGuard = remember(selectedSymbol) { SpotTickGuard() }
    var selectedPredictionId by remember { mutableStateOf<String?>(null) }
    var hoveredPredictionId by remember { mutableStateOf<String?>(null) }
    var settlementSnapshot by remember { mutableStateOf<SettlementSnapshot?>(null) }
    var nowTickMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowTickMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val isHistoricalLocked = settlementSnapshot != null
    val historicalLockedState = rememberUpdatedState(settlementSnapshot)
    var showCone by remember { mutableStateOf(true) }
    var showOracleBasis by remember { mutableStateOf(true) }
    var clockOffsetMs by remember { mutableStateOf(0L) }
    var oraclePriceUsd by remember { mutableStateOf<Double?>(null) }
    var oracleUpdatedAtMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(selectedSymbol) {
        // Clear stale pill bindings before the new coin's rows land.
        predictionViewModel?.clearSnapshotPill()
        // Drop spot prices cached for a previously selected symbol.
        spotPrices = emptyMap()
        spotSeries = emptyList()
        selectedPredictionId = null
        hoveredPredictionId = null
        settlementSnapshot = null
        spotTickGuard.reset()
        val seededSpot = uiState?.spotPrice ?: 0.0
        if (seededSpot > 0.0) {
            spotTickGuard.accept(seededSpot, System.currentTimeMillis(), System.currentTimeMillis())
        }
        // Prime historical Binance Spot klines (raw, no oracle offset baked in).
        if (selectedSymbol.isNotBlank()) {
            try {
                // Hydrate historical klines via REST GET /api/v3/klines (1m/5m intervals), raw Binance Spot only.
                val klines1m = binanceClient.fetchKlines(selectedSymbol, "1m", 200)
                val klines5m =
                    try {
                        binanceClient.fetchKlines(selectedSymbol, "5m", 50)
                    } catch (_: Exception) {
                        emptyList()
                    }
                val klines = if (klines1m.isNotEmpty()) klines1m else klines5m
                spotSeries = klines.map { it.closeTime to it.close }.filter { it.second > 0.0 }
                if (spotSeries.isEmpty()) {
                    spotSeries = klines.map { it.openTime to it.close }.filter { it.second > 0.0 }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                spotSeries = emptyList()
            }
        }
        try {
            clockOffsetMs = binanceClient.syncClock()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the previous offset on failure.
        }
        var backoffMs = 5_000L
        while (isActive) {
            if (selectedSymbol.isBlank()) {
                spotPrice = uiState?.spotPrice ?: 0.0
                oraclePriceUsd = null
                oracleUpdatedAtMs = null
                delay(1_000L)
                continue
            }
            val config = AssetOracleRegistry.configFor(selectedSymbol)
            val polledSpot =
                try {
                    binanceClient.fetchSpotPrice(selectedSymbol)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            if (polledSpot == null) {
                // Network failure: back off. A rejected outlier is a successful poll, so it
                // must not freeze or delay the next normal refresh.
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            } else {
                backoffMs = 5_000L
                val pollNowMs = System.currentTimeMillis()
                val pollDecision = spotTickGuard.accept(polledSpot, pollNowMs, pollNowMs)
                if (historicalLockedState.value == null && pollDecision.accepted && pollDecision.price != null) {
                    val acceptedSpot = pollDecision.price
                    spotPrice = acceptedSpot
                    spotPrices = spotPrices + (selectedSymbol to acceptedSpot)
                } else if (historicalLockedState.value == null) {
                    Log.d(
                        PREDICTION_TAG,
                        "SPOT_TICK_REJECT source=rest_ticker_price symbol=$selectedSymbol " +
                            "price=$polledSpot reason=${pollDecision.reason}",
                    )
                }
            }
            if (historicalLockedState.value == null && config.mapped && config.chainlinkBscFeedAddress != null) {
                val round =
                    try {
                        BscChainlinkClient.readLatestRound(config.chainlinkBscFeedAddress)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                oraclePriceUsd = round?.priceUsd
                oracleUpdatedAtMs = round?.updatedAtMs
            } else if (historicalLockedState.value != null) {
                // Keep locked snapshot values; do not overwrite.
            } else {
                oraclePriceUsd = null
                oracleUpdatedAtMs = null
            }
            delay(backoffMs)
        }
    }

    // Single shared spot snapshot per frame/asset (AlignedSpotState) so the coin selector
    // label, Spot sub-header, chart pill and readout never drift across UI regions.
    val alignedSpotState =
        remember(spotPrice, rows, oraclePriceUsd, oracleUpdatedAtMs, clockOffsetMs) {
            if (spotPrice > 0.0 && rows.isNotEmpty()) {
                val aligned =
                    alignPredictionToSpot(
                        spotPriceUsd = spotPrice,
                        oraclePriceUsd = oraclePriceUsd,
                        prediction = rows.first(),
                        oracleUpdatedAtMs = oracleUpdatedAtMs,
                        clockOffsetMs = clockOffsetMs,
                    )
                AlignedSpotState(
                    spotPrice = aligned.binanceSpotUsd,
                    priceToBeatSpotUsd = aligned.priceToBeatSpotUsd,
                    targetSpotEquivalentUsd = aligned.targetSpotEquivalentUsd,
                    spotDeltaToTargetUsd = aligned.spotDeltaToTargetUsd,
                    oracleBasisOffsetUsd = aligned.oracleBasisOffsetUsd,
                    isBasisStale = aligned.isBasisStale,
                    basisProvenance = aligned.provenance,
                    basisCapturedAtMs = aligned.basisCapturedAtMs,
                )
            } else {
                AlignedSpotState(
                    spotPrice = spotPrice,
                    priceToBeatSpotUsd = null,
                    targetSpotEquivalentUsd = null,
                    spotDeltaToTargetUsd = null,
                    oracleBasisOffsetUsd = null,
                    isBasisStale = false,
                )
            }
        }
    val alignedSpot = alignedSpotState.spotPrice

    LaunchedEffect(uiState?.selectedSymbol, uiState?.predictions, uiState?.horizonFilter) {
        val symbol = uiState?.selectedSymbol.orEmpty()
        if (predictionViewModel?.uiState?.value?.selectedSymbol != symbol) {
            predictionViewModel?.selectCoin(symbol)
        }
        predictionViewModel?.setPredictions(uiState?.predictions.orEmpty())
        predictionViewModel?.setHorizonFilter(uiState?.horizonFilter ?: "ALL")
    }

    fun alignedFor(row: PredictionEntity): AlignedPrediction? {
        val lockedSnapshot = settlementSnapshot
        val lockedRowMatches =
            lockedSnapshot != null &&
                row.id == (selectedPredictionId ?: lockedSnapshot.rowId.takeIf { it.isNotBlank() } ?: row.id)
        val rowSpot = if (lockedRowMatches) alignedSpot.takeIf { it > 0.0 } ?: spotPrices[row.symbol] ?: alignedSpot else spotPrices[row.symbol] ?: alignedSpot
        return if (rowSpot > 0.0) {
            alignPredictionToSpot(
                spotPriceUsd = rowSpot,
                // A locked snapshot row freezes its basis and staleness clock: live oracle
                // ticks cannot overwrite it and wall-clock time cannot age it stale.
                oraclePriceUsd = if (lockedRowMatches) null else oraclePriceUsd,
                prediction = row,
                oracleUpdatedAtMs = if (lockedRowMatches) null else oracleUpdatedAtMs,
                clockOffsetMs = clockOffsetMs,
                frozenAtMs = if (lockedRowMatches) lockedSnapshot.freezeReferenceMs().takeIf { it > 0L } else null,
            )
        } else {
            null
        }
    }

    val emptyMessage =
        if (predictions.isEmpty()) {
            "No forecasts for this coin yet"
        } else {
            "No forecasts match this time range"
        }

    val symbolPredictions = rows
    val settledRows = symbolPredictions.filter { it.settled }
    val validSettledRows = settledRows.filter { (it.realizedPrice ?: 0.0) > 0.0 }
    val settledCount = validSettledRows.size
    val hitCount = validSettledRows.count { it.inCone == true }
    val upDownHit = UpDownHitRate.calculate(validSettledRows)
    val hitRatePill =
        if (settledCount == 0) {
            "0/0 \u00b7 -- Cone"
        } else {
            "$hitCount/$settledCount \u00b7 ${String.format(java.util.Locale.US, "%.1f", hitCount.toDouble() / settledCount * 100.0)}% Cone"
        }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(BrandDark)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChronosDownloadBanner(uiState = uiState, onRetry = { vm?.retryChronosDownload() })

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CoinDropdown(
                coins = uiState?.allActiveCoins.orEmpty(),
                selectedSymbol = selectedSymbol,
                selectedSpotPrice = alignedSpot,
                onCoinSelected = { symbol ->
                    // Switch the coin in place so the new coin's predictions stay on screen.
                    vm?.selectCoin(symbol)
                    // Keep the prediction view model's coin in sync so stale market state
                    // cannot linger across a coin switch.
                    predictionViewModel?.selectCoin(symbol)
                },
                compact = true,
            )
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(SurfaceContainerHigh)
                        .border(1.dp, OutlineVariant, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = hitRatePill,
                    color = BrandAccent,
                    fontFamily = SpaceMono,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }

        var stripIndex by remember { mutableStateOf(0) }
        LaunchedEffect(selectedSymbol) { stripIndex = 0 }
        // Reconcile the pinned selection and historical snapshot with the visible rows
        // whenever the horizon view changes so a stale row can never stay selected.
        LaunchedEffect(selectedSymbol, horizonFilter) {
            predictionViewModel?.clearSnapshotPill()
            stripIndex = 0
            selectedPredictionId = null
            hoveredPredictionId = null
            settlementSnapshot = null
        }
        LaunchedEffect(rows.isEmpty()) { if (rows.isEmpty()) stripIndex = 0 }
        val stripRow = rows.getOrNull(stripIndex) ?: rows.firstOrNull()
        val nextStripRow = rows.getOrNull(stripIndex + 1)
        LaunchedEffect(stripRow?.id) {
            selectedPredictionId = null
            settlementSnapshot = null
        }
        val stripAligned = stripRow?.let { alignedFor(it) }
        val stripRoundMatches =
            stripRow != null &&
                predictionUiState.predictionMarketSymbol?.equals(stripRow.symbol, ignoreCase = true) == true &&
                predictionUiState.predictionMarketRoundEndMs == stripRow.targetTimestamp
        val stripLiveOdds =
            if (stripRow != null && stripRoundMatches) {
                predictionUiState.freshBoundMarketOdds(
                    symbol = stripRow.symbol,
                    horizon = stripRow.horizonId,
                    roundEndMs = stripRow.targetTimestamp,
                    nowMs = nowTickMs,
                )
            } else {
                null to null
            }
        val stripLiveUp = stripLiveOdds.first
        val stripLiveDown = stripLiveOdds.second

        // Compare Predict.fun's market Up probability with Chronos-3's Spot Up probability
        // for the round shown in the Decision Strip. The market id is looked up in the
        // Predict.fun series rounds, so a changed series layout cannot break the quote.
        LaunchedEffect(
            predictionViewModel,
            selectedSymbol,
            stripRow?.id,
            stripRow?.targetTimestamp,
            stripRow?.pUp,
            isHistoricalLocked,
        ) {
            if (isHistoricalLocked || stripRow == null || selectedSymbol.isBlank()) {
                predictionViewModel?.clearPredictionMarket(
                    if (isHistoricalLocked) "historical_locked" else "no_strip_row",
                )
            } else {
                predictionViewModel?.bindPredictionRound(
                    symbol = stripRow.symbol,
                    horizon = stripRow.horizonId,
                    roundEndMs = stripRow.targetTimestamp,
                    chronosSpotUpProb = stripRow.pUp,
                )
            }
        }
        DisposableEffect(predictionViewModel) {
            onDispose { predictionViewModel?.clearPredictionMarket() }
        }
        val observedLiveRoundMatches =
            stripRow != null &&
                predictionUiState.predictionMarketConnected &&
                predictionUiState.predictionMarketSymbol?.equals(stripRow.symbol, ignoreCase = true) == true &&
                predictionUiState.predictionMarketRoundEndMs == stripRow.targetTimestamp &&
                predictionUiState.predictionMarketHorizon.equals(stripRow.horizonId, ignoreCase = true) &&
                stripLiveUp != null &&
                stripLiveDown != null
        LaunchedEffect(
            vm,
            stripRow?.id,
            observedLiveRoundMatches,
            predictionUiState.marketImpliedUpProb,
            predictionUiState.marketImpliedDownProb,
        ) {
            val row = stripRow ?: return@LaunchedEffect
            if (observedLiveRoundMatches) {
                vm?.recordObservedMarketQuote(
                    predictionId = row.id,
                    marketUpOdds = predictionUiState.marketImpliedUpProb,
                    marketDownOdds = predictionUiState.marketImpliedDownProb,
                )
            }
        }

        val glanceHorizon =
            stripRow?.horizonId ?: horizonFilter.takeIf { it != "ALL" } ?: "--"
        val headerRowLocked = isHistoricalLocked && stripRow?.id == selectedPredictionId
        val headerRowBinding =
            stripRow?.let { rowBindingLabel(isLocked = headerRowLocked, targetTimestampMs = it.targetTimestamp) }
        HeaderStrip(
            priceToBeat = stripRow?.venuePriceToBeat ?: stripAligned?.priceToBeatSpotUsd ?: stripRow?.basePrice,
            roundStartMs = stripRow?.let { it.targetTimestamp - it.minutes * 60_000L } ?: 0L,
            roundEndMs = stripRow?.targetTimestamp ?: 0L,
            spotPrice = alignedSpot,
            spotDeltaToTargetUsd = stripAligned?.spotDeltaToTargetUsd,
            horizon = glanceHorizon,
            clockOffsetMs = clockOffsetMs,
            rowBindingLabel = headerRowBinding,
        )

        val status =
            uiState?.let { state ->
                when {
                    state.evaluationError != null -> "Forecast update failed. Try again shortly."
                    state.isEvaluating -> "Updating forecast for $baseSymbol\u2026"
                    else -> null
                }
            }
        if (status != null) {
            Text(
                text = status,
                color = if (uiState?.evaluationError != null) BrandBearish else TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        val readoutId = hoveredPredictionId ?: selectedPredictionId
        val chartRow = rows.firstOrNull { it.id == readoutId } ?: stripRow ?: rows.firstOrNull()
        // One alignment call per frame for the chart row (deduplicated).
        val chartAligned = chartRow?.let { alignedFor(it) }
        val chartHovered = hoveredPredictionId != null && chartRow?.id == hoveredPredictionId
        val chartRowLocked = isHistoricalLocked && chartRow?.id == selectedPredictionId
        val chartBindingLabel =
            chartRow?.let {
                rowBindingLabel(
                    isLocked = chartRowLocked,
                    targetTimestampMs = it.targetTimestamp,
                    isHover = chartHovered && !chartRowLocked,
                )
            }
        val chartTargetPrice = chartAligned?.priceToBeatSpotUsd ?: chartRow?.venuePriceToBeat ?: chartRow?.basePrice
        val chartAlignedTarget = chartAligned?.targetSpotEquivalentUsd
        val chartOracleBasis = chartAligned?.oracleBasisOffsetUsd
        val chartIsBasisStale = !chartRowLocked && (chartAligned?.isBasisStale == true)

        val basisHeaderText =
            when {
                !showOracleBasis -> "Basis: OFF"
                chartOracleBasis == null -> "Basis: --"
                chartIsBasisStale -> "Basis: delayed"
                else -> "Basis: ${String.format(java.util.Locale.US, "%.5f", chartOracleBasis)}"
            }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PRICE CHART",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                if (chartBindingLabel != null) {
                    Text(
                        text = "\u00b7 $chartBindingLabel",
                        color = if (chartRowLocked) BrandAmber else BrandAccent,
                        fontFamily = SpaceMono,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Cone: ${if (showCone) "ON" else "OFF"}",
                    color = if (showCone) TextSecondary else TextTertiary,
                    fontFamily = SpaceMono,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.clickable { showCone = !showCone },
                )
                Text(
                    text = "\u00b7",
                    color = TextTertiary,
                    fontFamily = SpaceMono,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = basisHeaderText,
                    color = if (chartIsBasisStale || chartOracleBasis == null) BrandAmber else TextSecondary,
                    fontFamily = SpaceMono,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.clickable { showOracleBasis = !showOracleBasis },
                )
            }
        }
        key(selectedSymbol) {
            SpotPredictionOverlayChart(
                spotSeries =
                    if (spotSeries.isNotEmpty()) {
                        spotSeries + if (spotPrice > 0.0) listOf(System.currentTimeMillis() to spotPrice) else emptyList()
                    } else if (spotPrice > 0.0) {
                        listOf(System.currentTimeMillis() to spotPrice)
                    } else {
                        emptyList()
                    },
                spotPrice = alignedSpot,
                targetPrice = chartTargetPrice,
                alignedTargetSpotEquivalent = chartAlignedTarget,
                predictions = rows,
                horizonFilter = horizonFilter,
                showCone = showCone,
                showOracleBasis = showOracleBasis,
                oracleBasisOffsetUsd = chartOracleBasis,
                isBasisStale = chartIsBasisStale,
                selectedPredictionId = selectedPredictionId,
                onPredictionSelected = { id ->
                    selectedPredictionId = id
                    val row = rows.firstOrNull { it.id == id }
                    if (row?.settled == true) {
                        settlementSnapshot = row.toSettlementSnapshot()
                    } else {
                        settlementSnapshot = null
                    }
                },
                hoveredPredictionId = hoveredPredictionId,
                onPredictionHovered = { hoveredPredictionId = it },
                isHistoricalLocked = chartRowLocked,
                rowBindingLabel = chartBindingLabel,
            )
        } // key(selectedSymbol)

        if (stripRow != null) {
            DecisionStrip(
                symbol = selectedSymbol,
                horizon = stripRow.horizonId,
                priceToBeat = stripRow.venuePriceToBeat ?: stripAligned?.priceToBeatSpotUsd ?: stripRow.basePrice,
                marketYesAskPrice = stripRow.marketYesAskPrice,
                spotDeltaToTargetUsd = stripAligned?.spotDeltaToTargetUsd,
                oracleBasisOffsetUsd = stripAligned?.oracleBasisOffsetUsd,
                isBasisStale = stripAligned?.isBasisStale == true,
                oracleSourceLabel = stripAligned?.oracleSource?.name ?: "NONE",
                marketImpliedUpProb = stripLiveUp,
                marketImpliedDownProb = stripLiveDown,
                pUp = stripRow.pUp,
                pDown = stripRow.pDown,
                gateReason = stripRow.gateReason,
                roundStartMs = stripRow.targetTimestamp - stripRow.minutes * 60_000L,
                roundEndMs = stripRow.targetTimestamp,
                isSettled = stripRow.settled,
                clockOffsetMs = clockOffsetMs,
                hasNextRound = nextStripRow != null,
                onSwitchToNextRound = if (nextStripRow != null) ({ stripIndex++ }) else null,
                marketStatus = if (stripRoundMatches) predictionUiState.predictionMarketStatus else null,
                marketConnected = stripLiveUp != null && stripLiveDown != null,
                upDownHitCount = upDownHit.hits,
                upDownTotal = upDownHit.total,
                upDownHitRate = upDownHit.rate,
                upDownFallbackTotal = upDownHit.fallbackTotal,
            )
        }

        // Compact historical lock bar: strictly between the Up/Down decision strip
        // and the crosshair readout, never in the top header.
        if (isHistoricalLocked) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(SurfaceContainerHigh)
                        .border(1.dp, BrandAmber.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Historical mode locked",
                    color = BrandAmber,
                    style = MaterialTheme.typography.labelMedium,
                )
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(BrandAccent)
                            .clickable {
                                predictionViewModel?.clearSnapshotPill()
                                settlementSnapshot = null
                                selectedPredictionId = null
                            }.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Return to Live",
                        color = BrandDark,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // One presentation projection owns the card counts, so the readout and the
        // PRICE PREDICTION card can each render at most once.
        val scryUiState = ScryUiState.ACTIVE_SCREEN
        val selectedRow = resolveCrosshairPrediction(rows, stripRow, selectedPredictionId, isHistoricalLocked)
        val selectedAligned = selectedRow?.let { alignedFor(it) }

        if (scryUiState.crosshairCardCount == 1) {
            val selectedRoundMatches =
                selectedRow != null &&
                    predictionUiState.predictionMarketSymbol?.equals(selectedRow.symbol, ignoreCase = true) == true &&
                    predictionUiState.predictionMarketRoundEndMs == selectedRow.targetTimestamp
            val selectedLiveOdds =
                if (selectedRow != null && selectedRoundMatches) {
                    predictionUiState.freshBoundMarketOdds(
                        symbol = selectedRow.symbol,
                        horizon = selectedRow.horizonId,
                        roundEndMs = selectedRow.targetTimestamp,
                        nowMs = nowTickMs,
                    )
                } else {
                    null to null
                }
            val selectedLiveUp = selectedLiveOdds.first
            val selectedLiveDown = selectedLiveOdds.second
            val pillInput =
                remember(
                    selectedRow,
                    selectedAligned,
                    alignedSpot,
                    selectedLiveUp,
                    selectedLiveDown,
                    isHistoricalLocked,
                    settlementSnapshot,
                    predictionUiState.predictionMarketStatus,
                    rows,
                    horizonFilter,
                ) {
                    SnapshotPillInput(
                        prediction = selectedRow,
                        aligned = selectedAligned,
                        spotPrice = alignedSpot,
                        marketImpliedUpProb =
                            if (isHistoricalLocked) null else selectedLiveUp ?: selectedRow?.marketYesAskPrice,
                        marketImpliedDownProb =
                            if (isHistoricalLocked) {
                                null
                            } else {
                                selectedLiveDown
                                    ?: selectedRow?.marketDownAskPrice
                                    ?: selectedRow?.marketYesAskPrice?.let { 1.0 - it }
                            },
                        isBasisStale = selectedAligned?.isBasisStale == true,
                        isHistoricalLocked = isHistoricalLocked,
                        settlementSnapshot = settlementSnapshot,
                        marketStatus = if (selectedRoundMatches) predictionUiState.predictionMarketStatus else null,
                        marketConnected = selectedLiveUp != null && selectedLiveDown != null,
                        oracleSourceLabel = selectedAligned?.oracleSource?.name ?: "NONE",
                        scopedRows = rows,
                        activeHorizon = horizonFilter.takeIf { it != "ALL" } ?: selectedRow?.horizonId,
                        rowBindingLabel = selectedRow?.let { rowBindingLabel(isLocked = isHistoricalLocked, targetTimestampMs = it.targetTimestamp) },
                    )
                }
            LaunchedEffect(pillInput) {
                predictionViewModel?.updateSnapshotPill(pillInput)
            }
            val fallbackPillState = remember(pillInput) { SnapshotPillMapper.map(pillInput) }
            SelectedPointReadout(
                state = if (predictionViewModel != null) snapshotPillUiState else fallbackPillState,
            )
        }

        if (scryUiState.predictionCardCount == 1) {
            PredictionLedgerSection(
                horizonFilter = horizonFilter,
                onFilterChange = { vm?.setHorizonFilter(it) },
                onClearClick = {
                    predictionViewModel?.clearSnapshotPill()
                    vm?.clearLedger()
                    predictionViewModel?.clearPredictions()
                    settlementSnapshot = null
                    selectedPredictionId = null
                    hoveredPredictionId = null
                    stripIndex = 0
                },
                onExportClick = { vm?.exportAndShareAuditCsv() },
                rows = rows,
                basisOf = { row ->
                    val rowSpot = spotPrices[row.symbol] ?: alignedSpot
                    if (rowSpot > 0.0) {
                        alignedFor(row)?.oracleBasisOffsetUsd
                            ?: if (AssetOracleRegistry.isMapped(row.symbol)) row.oracleBasisOffsetUsd else null
                    } else {
                        row.oracleBasisOffsetUsd
                    }
                },
                alignmentOf = { row -> alignedFor(row) },
                emptyMessage = emptyMessage,
                clockOffsetMs = clockOffsetMs,
                showSettled = predictionUiState.showSettled,
                onToggleSettled = { value -> predictionViewModel?.setShowSettled(value) },
                selectedPredictionId = selectedPredictionId,
                onPredictionSelected = { id ->
                    selectedPredictionId = id
                    val row = rows.firstOrNull { it.id == id }
                    if (row?.settled == true) {
                        settlementSnapshot = row.toSettlementSnapshot()
                    } else {
                        settlementSnapshot = null
                    }
                },
                hoveredPredictionId = hoveredPredictionId,
                onPredictionHovered = { hoveredPredictionId = it },
            )
        }
    }
}
