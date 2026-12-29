package org.daemonlogic.scry.ui.screens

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
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.BinanceSpotWebSocketClient
import org.daemonlogic.scry.data.network.BscChainlinkClient
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.AlignedPrediction
import org.daemonlogic.scry.domain.AlignedSpotState
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.UpDownHitRate
import org.daemonlogic.scry.domain.alignPredictionToSpot
import org.daemonlogic.scry.domain.alignment.AssetOracleRegistry
import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.CoinDropdown
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.HeaderStrip
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.daemonlogic.scry.ui.components.SpotPredictionOverlayChart
import org.daemonlogic.scry.ui.model.ScryUiState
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
    val selectedSymbol = predictionUiState.selectedSymbol
    val baseSymbol = if (selectedSymbol.isBlank()) "\u2014" else ReferenceCoins.baseSymbol(selectedSymbol)
    val predictions = predictionUiState.predictions
    val horizonFilter = predictionUiState.horizonFilter
    val rows =
        remember(predictions, horizonFilter, selectedSymbol) {
            predictions
                .filter { it.symbol.equals(selectedSymbol, ignoreCase = true) }
                .filter { horizonFilter == "ALL" || it.horizonId == horizonFilter }
        }

    val binanceClient = remember { ResilientBinanceClient() }
    val spotWebSocketClient = remember { BinanceSpotWebSocketClient() }
    DisposableEffect(spotWebSocketClient) {
        onDispose { spotWebSocketClient.close() }
    }
    var spotPrice by remember { mutableStateOf(uiState?.spotPrice ?: 0.0) }
    var spotPrices by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var spotSeries by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }
    var selectedPredictionId by remember { mutableStateOf<String?>(null) }
    var hoveredPredictionId by remember { mutableStateOf<String?>(null) }
    var settlementSnapshot by remember { mutableStateOf<SettlementSnapshot?>(null) }
    val isHistoricalLocked = settlementSnapshot != null
    val historicalLockedState = rememberUpdatedState(settlementSnapshot)
    var showCone by remember { mutableStateOf(true) }
    var showOracleBasis by remember { mutableStateOf(true) }
    var clockOffsetMs by remember { mutableStateOf(0L) }
    var oraclePriceUsd by remember { mutableStateOf<Double?>(null) }
    var oracleUpdatedAtMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(selectedSymbol) {
        // Drop spot prices cached for a previously selected symbol.
        spotPrices = emptyMap()
        spotSeries = emptyList()
        selectedPredictionId = null
        hoveredPredictionId = null
        settlementSnapshot = null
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
        // Primary spot source: WebSocket ticks. Runs concurrently with the REST
        // polling loop below so oracle reads and clock sync still happen.
        if (selectedSymbol.isNotBlank()) {
            launch {
                try {
                    spotWebSocketClient.priceFlow(selectedSymbol).collect { price ->
                        if (historicalLockedState.value == null && price > 0.0) {
                            spotPrice = price
                            spotPrices = spotPrices + (selectedSymbol to price)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // REST polling below keeps spot and oracle fresh.
                }
            }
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
            if (historicalLockedState.value == null && polledSpot != null && polledSpot > 0.0) {
                spotPrice = polledSpot
                spotPrices = spotPrices + (selectedSymbol to polledSpot)
                backoffMs = 5_000L
            } else {
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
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
        val rowSpot = spotPrices[row.symbol] ?: alignedSpot
        return if (rowSpot > 0.0) {
            alignPredictionToSpot(
                spotPriceUsd = rowSpot,
                oraclePriceUsd = oraclePriceUsd,
                prediction = row,
                oracleUpdatedAtMs = oracleUpdatedAtMs,
                clockOffsetMs = clockOffsetMs,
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
            "0/0 \u00b7 -- Hit"
        } else {
            "$hitCount/$settledCount \u00b7 ${String.format(java.util.Locale.US, "%.1f", hitCount.toDouble() / settledCount * 100.0)}% Hit"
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

        if (isHistoricalLocked) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Historical mode locked",
                    color = BrandAmber,
                    style = MaterialTheme.typography.labelMedium,
                )
                Button(onClick = {
                    settlementSnapshot = null
                    selectedPredictionId = null
                }) {
                    Text("Return to Live")
                }
            }
        }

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
        LaunchedEffect(rows.isEmpty()) { if (rows.isEmpty()) stripIndex = 0 }
        val stripRow = rows.getOrNull(stripIndex) ?: rows.firstOrNull()
        val nextStripRow = rows.getOrNull(stripIndex + 1)
        val stripAligned = stripRow?.let { alignedFor(it) }

        // Compare Predict.fun's market Up probability with Chronos-3's Spot Up probability
        // for the round shown in the Decision Strip. The market id is looked up in the
        // Predict.fun series rounds, so a changed series layout cannot break the quote.
        LaunchedEffect(predictionViewModel, stripRow?.id, stripRow?.targetTimestamp, stripRow?.pUp) {
            if (stripRow == null || selectedSymbol.isBlank()) {
                predictionViewModel?.clearPredictionMarket()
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
                predictionUiState.predictionMarketRoundEndMs == stripRow.targetTimestamp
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
        HeaderStrip(
            priceToBeat = stripAligned?.priceToBeatSpotUsd ?: stripRow?.basePrice,
            roundStartMs = stripRow?.let { it.targetTimestamp - it.minutes * 60_000L } ?: 0L,
            roundEndMs = stripRow?.targetTimestamp ?: 0L,
            spotPrice = alignedSpot,
            spotDeltaToTargetUsd = stripAligned?.spotDeltaToTargetUsd,
            horizon = glanceHorizon,
            clockOffsetMs = clockOffsetMs,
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
        val chartRow =
            (predictionUiState.predictions.filter { it.symbol.equals(selectedSymbol, ignoreCase = true) })
                .firstOrNull { it.id == readoutId } ?: rows.firstOrNull()
        val chartTargetPrice = chartRow?.basePrice ?: rows.firstOrNull()?.basePrice
        val chartAlignedTarget =
            chartRow?.let { r -> alignedFor(r)?.targetSpotEquivalentUsd }
                ?: rows.firstOrNull()?.let { r -> alignedFor(r)?.targetSpotEquivalentUsd }
        val chartOracleBasis =
            chartRow?.let { r ->
                val rowSpot = spotPrices[r.symbol] ?: alignedSpot
                if (rowSpot > 0.0) alignedFor(r)?.oracleBasisOffsetUsd else r.oracleBasisOffsetUsd
            }
        val chartIsBasisStale = chartRow?.let { r -> alignedFor(r)?.isBasisStale } ?: false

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
            Text(
                text = "PRICE CHART",
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            )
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
            )
        } // key(selectedSymbol)

        if (stripRow != null) {
            val stripLiveRoundMatches =
                predictionUiState.predictionMarketSymbol?.equals(stripRow.symbol, ignoreCase = true) == true &&
                    predictionUiState.predictionMarketRoundEndMs == stripRow.targetTimestamp
            val stripLiveUp = if (stripLiveRoundMatches) predictionUiState.marketImpliedUpProb else null
            val stripLiveDown = if (stripLiveRoundMatches) predictionUiState.marketImpliedDownProb else null
            DecisionStrip(
                symbol = selectedSymbol,
                horizon = stripRow.horizonId,
                priceToBeat = stripAligned?.priceToBeatSpotUsd ?: stripRow.basePrice,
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
                marketStatus = if (stripLiveRoundMatches) predictionUiState.predictionMarketStatus else null,
                marketConnected = stripLiveRoundMatches && predictionUiState.predictionMarketConnected,
                upDownHitCount = upDownHit.hits,
                upDownTotal = upDownHit.total,
                upDownHitRate = upDownHit.rate,
            )
        }

        // One presentation projection owns the card counts, so the readout and the
        // PRICE PREDICTION card can each render at most once.
        val scryUiState = ScryUiState.ACTIVE_SCREEN
        val selectedRow =
            (predictionUiState.predictions.filter { it.symbol.equals(selectedSymbol, ignoreCase = true) })
                .firstOrNull { it.id == readoutId }
        val selectedAligned = selectedRow?.let { alignedFor(it) }

        if (scryUiState.crosshairCardCount == 1) {
            val selectedLiveRoundMatches =
                selectedRow != null &&
                    predictionUiState.predictionMarketSymbol?.equals(selectedRow.symbol, ignoreCase = true) == true &&
                    predictionUiState.predictionMarketRoundEndMs == selectedRow.targetTimestamp
            val selectedLiveUp = if (selectedLiveRoundMatches) predictionUiState.marketImpliedUpProb else null
            val selectedLiveDown = if (selectedLiveRoundMatches) predictionUiState.marketImpliedDownProb else null
            SelectedPointReadout(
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
                marketStatus = if (selectedLiveRoundMatches) predictionUiState.predictionMarketStatus else null,
                marketConnected = selectedLiveRoundMatches && predictionUiState.predictionMarketConnected,
                oracleSourceLabel = selectedAligned?.oracleSource?.name ?: "NONE",
            )
        }

        if (scryUiState.predictionCardCount == 1) {
            PredictionLedgerSection(
                horizonFilter = horizonFilter,
                onFilterChange = { vm?.setHorizonFilter(it) },
                onClearClick = {
                    vm?.clearLedger()
                    predictionViewModel?.clearPredictions()
                    settlementSnapshot = null
                    selectedPredictionId = null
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
