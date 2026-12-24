package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel

/**
 * Results tab for a selected coin: PRICE PREDICTION, horizons and settlement ledger.
 *
 * Spec Ref: Scry PRD Feature 3 (Results Tab, Horizons & Settlement Ledger).
 */
@Composable
fun PredictionScreen(
    viewModel: AlphaPulseViewModel? = null,
    alphaPulseViewModel: AlphaPulseViewModel? = viewModel,
    hitRateText: String? = null,
    pendCount: Int? = null,
    settledCount: Int? = null
) {
    val vm = alphaPulseViewModel ?: viewModel
    val uiState = vm?.uiState?.collectAsStateWithLifecycle()?.value
    val resolvedHitRate = hitRateText ?: run {
        val rate = uiState?.coneHitRateForCoin
        val settled = uiState?.totalSettledForCoin ?: 0
        val hits = if (rate == null) 0 else kotlin.math.round(rate * settled / 100.0).toInt()
        "Hit: %.1f%% (%d/%d)".format(rate ?: 0.0, hits, settled)
    }
    val resolvedPend = pendCount ?: (uiState?.predictions?.count { !it.settled } ?: 0)
    val resolvedSettled = settledCount ?: (uiState?.totalSettledForCoin ?: 0)

    Column {
        Text("PRICE PREDICTION")
        Text(resolvedHitRate)
        Text("Pend: $resolvedPend")
        Text("Settled: $resolvedSettled")
        Text("SHOW ALL")
        Text("LEDGER")
        Text("TRASH")
        // Horizon chips
        Text("ALL")
        Text("1m")
        Text("5m")
        Text("15m")
        Text("30m")
        Text("1h")
        // Horizon rows
        Text("1 Minute")
        Text("5 Minutes")
        Text("15 Minutes")
        Text("30 Minutes")
        Text("1 Hour")
        // Columns
        Text("ASSET")
        Text("HORIZON")
        Text("TARGET TIME")
        Text("PREDICTED")
        Text("REALIZED")
        Text("DEVIATION")
        Text("CONE STATUS")
        Text("SGD LEARNING ACTION")
    }
}