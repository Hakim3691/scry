package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.data.network.BinanceSpotWebSocketClient
import org.daemonlogic.scry.data.network.BscChainlinkClient
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.AlignedPrediction
import org.daemonlogic.scry.domain.AlignedSpotState
import org.daemonlogic.scry.domain.alignPredictionToSpot
import org.daemonlogic.scry.domain.alignment.AssetOracleRegistry
import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.daemonlogic.scry.ui.components.CoinDropdown
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.HeaderStrip
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.daemonlogic.scry.ui.components.SpotPredictionOverlayChart
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.theme.BrandNeural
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
                        if (price > 0.0) {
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
            if (polledSpot != null && polledSpot > 0.0) {
                spotPrice = polledSpot
                spotPrices = spotPrices + (selectedSymbol to polledSpot)
                backoffMs = 5_000L
            } else {
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            }
            if (config.mapped && config.chainlinkBscFeedAddress != null) {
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
        predictionViewModel?.selectCoin(uiState?.selectedSymbol.orEmpty())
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
            "No forecast rows for this coin yet"
        } else {
            "No forecast rows match the active filter"
        }

    val symbolPredictions = predictions.filter { it.symbol.equals(selectedSymbol, ignoreCase = true) }
    val settledCount = symbolPredictions.count { it.settled }
    val hitCount = symbolPredictions.count { it.settled && it.inCone == true }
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
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChronosDownloadBanner(uiState = uiState, onRetry = { vm?.retryChronosDownload() })

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Scry",
                color = org.daemonlogic.scry.ui.theme.TextPrimary,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceGrotesk,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = hitRatePill,
                    color = org.daemonlogic.scry.ui.theme.BrandAccent,
                    fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        CoinDropdown(
            coins = uiState?.allActiveCoins.orEmpty(),
            selectedSymbol = selectedSymbol,
            selectedSpotPrice = alignedSpot,
            onCoinSelected = { symbol ->
                // Switch the coin in place so the new coin's predictions stay on screen.
                vm?.selectCoin(symbol)
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val spot = alignedSpot
            if (spot > 0.0) {
                Text(
                    text = "Spot ${Formatters.formatPrice5Dec(spot)}",
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }

        var stripIndex by remember { mutableStateOf(0) }
        LaunchedEffect(selectedSymbol) { stripIndex = 0 }
        val stripRow = rows.getOrNull(stripIndex) ?: rows.firstOrNull()
        val nextStripRow = rows.getOrNull(stripIndex + 1)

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

        val heroDelta = alignedSpotState.spotDeltaToTargetUsd
        val heroRoundEndMs = stripRow?.targetTimestamp ?: 0L
        var heroNowMs by remember(heroRoundEndMs, clockOffsetMs) { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(heroRoundEndMs, clockOffsetMs) {
            while (true) {
                heroNowMs = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000L)
            }
        }
        val heroRemainingMs = heroRoundEndMs - (heroNowMs + clockOffsetMs)
        val heroCountdown =
            if (heroRoundEndMs <= 0L || heroRemainingMs <= 0L) {
                "ENDED"
            } else {
                val total = if (heroRemainingMs < 0L) 0L else heroRemainingMs
                val mins = (total / 60_000L).toInt()
                val secs = ((total % 60_000L) / 1000L).toInt()
                String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
            }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Live spot price",
                    color = org.daemonlogic.scry.ui.theme.TextTertiary,
                    fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = if (alignedSpot > 0.0) Formatters.formatPrice5Dec(alignedSpot) else "--",
                    color = org.daemonlogic.scry.ui.theme.TextPrimary,
                    fontFamily = org.daemonlogic.scry.ui.theme.SpaceGrotesk,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (heroDelta != null) {
                    val deltaColor = if (heroDelta >= 0.0) org.daemonlogic.scry.ui.theme.BrandBullish else org.daemonlogic.scry.ui.theme.BrandBearish
                    Text(
                        text = String.format(java.util.Locale.US, "%s$%.2f", if (heroDelta >= 0.0) "+" else "-", kotlin.math.abs(heroDelta)),
                        color = deltaColor,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(999.dp),
                            ).background(org.daemonlogic.scry.ui.theme.BrandCard)
                            .border(
                                1.dp,
                                org.daemonlogic.scry.ui.theme.BrandBorder,
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(999.dp),
                            ).padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Closes in $heroCountdown",
                        color = if (heroCountdown == "ENDED") org.daemonlogic.scry.ui.theme.BrandBearish else org.daemonlogic.scry.ui.theme.TextPrimary,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        HeaderStrip(
            priceToBeat = alignedSpotState.priceToBeatSpotUsd ?: stripRow?.basePrice,
            spotPrice = alignedSpot,
            spotDeltaToTargetUsd = alignedSpotState.spotDeltaToTargetUsd,
            roundStartMs = stripRow?.let { it.targetTimestamp - it.minutes * 60_000L } ?: 0L,
            roundEndMs = stripRow?.targetTimestamp ?: 0L,
            clockOffsetMs = clockOffsetMs,
            targetPrice = alignedSpotState.targetSpotEquivalentUsd ?: stripRow?.basePrice,
        )

        val status =
            uiState?.let { state ->
                when {
                    state.evaluationError != null -> "Inference error: ${state.evaluationError}"
                    state.isEvaluating -> "Running inference for $baseSymbol\u2026"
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

        val chartTargetPrice = rows.firstOrNull()?.basePrice
        val chartAlignedTarget =
            rows.firstOrNull()?.let { r -> alignedFor(r)?.targetSpotEquivalentUsd }
        val chartOracleBasis =
            rows.firstOrNull()?.let { r ->
                val rowSpot = spotPrices[r.symbol] ?: alignedSpot
                if (rowSpot > 0.0) alignedFor(r)?.oracleBasisOffsetUsd else r.oracleBasisOffsetUsd
            }
        val chartIsBasisStale = rows.firstOrNull()?.let { r -> alignedFor(r)?.isBasisStale } ?: false

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Cone: ${if (showCone) "ON" else "OFF"}",
                color = if (showCone) BrandAccent else TextTertiary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable { showCone = !showCone },
            )
            Text(
                text = "Basis: ${if (showOracleBasis) "ON" else "OFF"}",
                color = if (showOracleBasis) BrandNeural else TextTertiary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable { showOracleBasis = !showOracleBasis },
            )
        }

        Text(
            text = "PRICE CHART",
            color = org.daemonlogic.scry.ui.theme.TextTertiary,
            fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
            style = MaterialTheme.typography.labelSmall,
        )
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
                onPredictionSelected = { selectedPredictionId = it },
                hoveredPredictionId = hoveredPredictionId,
                onPredictionHovered = { hoveredPredictionId = it },
            )
        } // key(selectedSymbol)

        if (stripRow != null) {
            val stripAligned = alignedFor(stripRow)
            DecisionStrip(
                symbol = selectedSymbol,
                horizon = stripRow.horizonId,
                priceToBeat = alignedSpotState.priceToBeatSpotUsd ?: stripRow.basePrice,
                marketYesAskPrice = stripRow.marketYesAskPrice ?: 0.52,
                spotDeltaToTargetUsd = alignedSpotState.spotDeltaToTargetUsd,
                oracleBasisOffsetUsd = alignedSpotState.oracleBasisOffsetUsd,
                isBasisStale = alignedSpotState.isBasisStale,
                oracleSourceLabel = stripAligned?.oracleSource?.name ?: "NONE",
                marketImpliedUpProb = predictionUiState.marketImpliedUpProb,
                pUp = stripRow.pUp,
                pDown = stripRow.pDown,
                gateReason = stripRow.gateReason,
                roundStartMs = stripRow.targetTimestamp - stripRow.minutes * 60_000L,
                roundEndMs = stripRow.targetTimestamp,
                isSettled = stripRow.settled,
                clockOffsetMs = clockOffsetMs,
                hasNextRound = nextStripRow != null,
                onSwitchToNextRound = if (nextStripRow != null) ({ stripIndex++ }) else null,
            )
        }

        val readoutId = hoveredPredictionId ?: selectedPredictionId
        val selectedRow =
            (predictionUiState.predictions.filter { it.symbol.equals(selectedSymbol, ignoreCase = true) })
                .firstOrNull { it.id == readoutId }
        val selectedAligned = selectedRow?.let { alignedFor(it) }

        SelectedPointReadout(
            prediction = selectedRow,
            aligned = selectedAligned,
            spotPrice = alignedSpot,
        )

        PredictionLedgerSection(
            horizonFilter = horizonFilter,
            onFilterChange = { vm?.setHorizonFilter(it) },
            onClearClick = { vm?.clearLedger() },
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
            onPredictionSelected = { selectedPredictionId = it },
            hoveredPredictionId = hoveredPredictionId,
            onPredictionHovered = { hoveredPredictionId = it },
        )

        if (selectedRow != null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(
                            androidx.compose.foundation.shape
                                .RoundedCornerShape(10.dp),
                        ).background(org.daemonlogic.scry.ui.theme.BrandSurface)
                        .border(
                            1.dp,
                            org.daemonlogic.scry.ui.theme.BrandBorder,
                            androidx.compose.foundation.shape
                                .RoundedCornerShape(10.dp),
                        ).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "TRACK RECORD DETAIL",
                    color = org.daemonlogic.scry.ui.theme.TextTertiary,
                    fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Asset: ${selectedRow.symbol}",
                        color = org.daemonlogic.scry.ui.theme.TextPrimary,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Horizon: ${selectedRow.horizonLabel}",
                        color = org.daemonlogic.scry.ui.theme.TextPrimary,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Predicted: ${Formatters.formatPrice5Dec(selectedRow.predictedPrice)}",
                        color = org.daemonlogic.scry.ui.theme.TextPrimary,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Realized: ${selectedRow.realizedPrice?.let { Formatters.formatPrice5Dec(it) } ?: "--"}",
                        color = org.daemonlogic.scry.ui.theme.TextPrimary,
                        fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
