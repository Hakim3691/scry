package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.daemonlogic.scry.ui.components.CoinDropdown
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandDark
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

    LaunchedEffect(uiState?.selectedSymbol, uiState?.predictions, uiState?.horizonFilter) {
        predictionViewModel?.selectCoin(uiState?.selectedSymbol.orEmpty())
        predictionViewModel?.setPredictions(uiState?.predictions.orEmpty())
        predictionViewModel?.setHorizonFilter(uiState?.horizonFilter ?: "ALL")
    }
    val emptyMessage =
        if (predictions.isEmpty()) {
            "No forecast rows for this coin yet"
        } else {
            "No forecast rows match the active filter"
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

        CoinDropdown(
            coins = uiState?.allActiveCoins.orEmpty(),
            selectedSymbol = selectedSymbol,
            onCoinSelected = { symbol ->
                vm?.selectCoin(symbol)
                onChangeCoin()
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val spot = uiState?.spotPrice ?: 0.0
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
            // Compact asset pill / re-selector inside the header (PRD §3 UI).
            Row(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(BrandCard)
                        .border(BorderStroke(1.dp, BrandBorder), RoundedCornerShape(50))
                        .clickable { onChangeCoin() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = baseSymbol,
                    color = BrandAccent,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(text = " \u25BE", color = BrandAccent)
            }
        }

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

        PredictionLedgerSection(
            horizonFilter = horizonFilter,
            onFilterChange = { vm?.setHorizonFilter(it) },
            onClearClick = { vm?.clearLedger() },
            onExportClick = { vm?.exportAndShareAuditCsv() },
            rows = rows,
            emptyMessage = emptyMessage,
        )

        Text(
            text = "All horizons clamped to the Chronos-3 model horizon (\u2264 64).",
            color = TextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}
