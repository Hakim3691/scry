package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.domain.decision.DecisionStripCalculator
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.viewmodel.DecisionStripState
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel

/** Dark-green themed Decision Strip card. */
@Composable
fun DecisionStrip(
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
) {
    val key = symbol + horizon
    val vmState = viewModel?.decisionStripState(symbol, horizon) ?: DecisionStripState()
    var upPct by remember(key) { mutableStateOf(if (vmState.upPct != 0.0) vmState.upPct else pUp * 100.0) }
    var downPct by remember(key) { mutableStateOf(if (vmState.downPct != 0.0) vmState.downPct else pDown * 100.0) }
    var stake by remember(key) { mutableStateOf(vmState.stakeUsd) }
    var feePct by remember(key) { mutableStateOf(vmState.feeRate * 100.0) }
    var priceToBeatOverrideText by remember(key) { mutableStateOf(vmState.priceToBeatOverride?.toString().orEmpty()) }

    fun pushState() {
        viewModel?.updateDecisionStripState(
            symbol,
            horizon,
            DecisionStripState(
                upPct = upPct,
                downPct = downPct,
                stakeUsd = stake,
                feeRate = feePct / 100.0,
                priceToBeatOverride = priceToBeatOverrideText.toDoubleOrNull(),
            ),
        )
    }

    val effectivePriceToBeat = priceToBeatOverrideText.toDoubleOrNull() ?: priceToBeat
    val result =
        DecisionStripCalculator.calculate(
            roundStartMs = if (roundStartMs > 0L) roundStartMs else System.currentTimeMillis() - 300_000L,
            roundEndMs = if (roundEndMs > 0L) roundEndMs else System.currentTimeMillis() + 300_000L,
            nowMs = System.currentTimeMillis(),
            impliedUp = upPct,
            impliedDown = downPct,
            pUp = pUp,
            pDown = pDown,
            stakeUsd = stake,
            feeRate = feePct / 100.0,
            askPrice = 0.5,
            oracleSource = oracleSourceLabel,
            isBasisStale = isBasisStale,
            oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            spotDeltaToTargetUsd = spotDeltaToTargetUsd,
        )

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(Color(0xFF0D2B1F), RoundedCornerShape(10.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Round: ${result.roundWindow}", color = TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Countdown: ${result.countdown}", color = if (result.isNearExpiry || result.isRoundExpired) Color(0xFFFF5252) else TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Price to Beat: ${effectivePriceToBeat?.let { String.format(java.util.Locale.US, "%.5f", it) } ?: "N/A"} (Auto (prev close))", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Up %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            TextField(value = upPct.toString(), onValueChange = {
                upPct = it.toDoubleOrNull() ?: upPct
                pushState()
            }, modifier = Modifier.weight(1f))
            Text(text = "Down %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            TextField(value = downPct.toString(), onValueChange = {
                downPct = it.toDoubleOrNull() ?: downPct
                pushState()
            }, modifier = Modifier.weight(1f))
            Text(text = "Vig: ${String.format(java.util.Locale.US, "%.2f", result.overroundPct)}%", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Up Edge: ${String.format(java.util.Locale.US, "%.3f", result.upEdge)}", color = if (result.upEdge >= 0) Color(0xFF4CAF50) else Color(0xFFFF5252), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Down Edge: ${String.format(java.util.Locale.US, "%.3f", result.downEdge)}", color = if (result.downEdge >= 0) Color(0xFF4CAF50) else Color(0xFFFF5252), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Stake (USDT)", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            TextField(value = stake.toString(), onValueChange = {
                stake = it.toDoubleOrNull() ?: stake
                pushState()
            }, modifier = Modifier.weight(1f))
            Text(text = "Fee %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            TextField(value = feePct.toString(), onValueChange = {
                feePct = it.toDoubleOrNull() ?: feePct
                pushState()
            }, modifier = Modifier.weight(1f))
            Text(text = "Est. Shares: ${result.estimatedShares?.let { String.format(java.util.Locale.US, "%.4f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "To Win (+$): ${result.potentialProfitUsd?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Break-Even %: ${result.breakEvenProb?.let { String.format(java.util.Locale.US, "%.2f", it * 100.0) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Trade Gate: $gateReason", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            if (result.isBasisRiskHigh) {
                Text(text = "BASIS RISK — NO TRADE", color = Color(0xFFFF5252), fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}

@Composable
fun DecisionStripCard(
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
