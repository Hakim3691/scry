package org.daemonlogic.scry.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel

@Composable
fun DecisionStripCardAlias(
    symbol: String,
    horizon: String,
    priceToBeat: Double?,
    spotPrice: Double,
    spotDeltaToTargetUsd: Double?,
    oracleBasisOffsetUsd: Double?,
    isBasisStale: Boolean,
    oracleSourceLabel: String = "NONE",
    pUp: Double = 0.0,
    pDown: Double = 0.0,
    gateReason: String = "",
    roundStartMs: Long = 0L,
    roundEndMs: Long = 0L,
    viewModel: PredictionViewModel? = null,
    modifier: Modifier = Modifier,
) = DecisionStrip(
    symbol = symbol,
    horizon = horizon,
    priceToBeat = priceToBeat,
    spotPrice = spotPrice,
    spotDeltaToTargetUsd = spotDeltaToTargetUsd,
    oracleBasisOffsetUsd = oracleBasisOffsetUsd,
    isBasisStale = isBasisStale,
    oracleSourceLabel = oracleSourceLabel,
    pUp = pUp,
    pDown = pDown,
    gateReason = gateReason,
    roundStartMs = roundStartMs,
    roundEndMs = roundEndMs,
    viewModel = viewModel,
    modifier = modifier,
)
