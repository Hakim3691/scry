package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import org.daemonlogic.scry.ui.viewmodel.DecisionStripState
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Dark-green themed Decision Strip card. */
@Composable
fun DecisionStrip(
    symbol: String,
    horizon: String,
    priceToBeat: Double?,
    spotDeltaToTargetUsd: Double?,
    oracleBasisOffsetUsd: Double?,
    marketYesAskPrice: Double = 0.52,
    isBasisStale: Boolean,
    oracleSourceLabel: String = "NONE",
    pUp: Double = 0.0,
    pDown: Double = 0.0,
    gateReason: String = "",
    roundStartMs: Long = 0L,
    roundEndMs: Long = 0L,
    isSettled: Boolean = false,
    clockOffsetMs: Long = 0L,
    hasNextRound: Boolean = false,
    onSwitchToNextRound: (() -> Unit)? = null,
    viewModel: PredictionViewModel? = null,
    modifier: Modifier = Modifier,
) {
    val key = symbol + horizon
    val vmState = viewModel?.decisionStripState(symbol, horizon) ?: DecisionStripState()
    val initialUp = if (vmState.upPct != 0.0) vmState.upPct else pUp * 100.0
    val initialDown = if (vmState.downPct != 0.0) vmState.downPct else pDown * 100.0
    val initialStake = if (vmState.stakeUsd > 0.0) vmState.stakeUsd else 1.0
    val initialFee = if (vmState.feeRate != 0.0) vmState.feeRate * 100.0 else 0.0

    var upText by remember(key) { mutableStateOf(String.format(Locale.US, "%.2f", initialUp)) }
    var downText by remember(key) { mutableStateOf(String.format(Locale.US, "%.2f", initialDown)) }
    var stakeText by remember(key) { mutableStateOf(String.format(Locale.US, "%.1f", initialStake)) }
    var feeText by remember(key) { mutableStateOf(String.format(Locale.US, "%.2f", initialFee)) }

    val upPct = upText.toDoubleOrNull() ?: 0.0
    val downPct = downText.toDoubleOrNull() ?: 0.0
    val stake = stakeText.toDoubleOrNull() ?: 0.0
    val feePct = feeText.toDoubleOrNull() ?: 0.0

    fun pushState() {
        viewModel?.updateDecisionStripState(
            symbol,
            horizon,
            DecisionStripState(
                upPct = upPct,
                downPct = downPct,
                stakeUsd = stake,
                feeRate = feePct / 100.0,
                priceToBeatOverride = null,
            ),
        )
    }

    val result =
        DecisionStripCalculator.calculate(
            roundStartMs = roundStartMs,
            roundEndMs = roundEndMs,
            nowMs = System.currentTimeMillis(),
            impliedUp = upPct,
            impliedDown = downPct,
            pUp = pUp,
            pDown = pDown,
            stakeUsd = stake,
            feeRate = feePct / 100.0,
            askPrice = 0.5,
            marketYesAskPrice = marketYesAskPrice,
            oracleSource = oracleSourceLabel,
            isBasisStale = isBasisStale,
            oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            spotDeltaToTargetUsd = spotDeltaToTargetUsd,
            clockOffsetMs = clockOffsetMs,
            isSettled = isSettled,
        )

    val expiryFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    expiryFmt.timeZone = TimeZone.getTimeZone("UTC")
    val expiryText = if (roundEndMs > 0L) expiryFmt.format(java.util.Date(roundEndMs)) else "N/A"

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(Color(0xFF0D2B1F), RoundedCornerShape(10.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Round: ${result.roundWindow}", color = TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Countdown: ${result.countdown}", color = if (result.isNearExpiry || result.isRoundExpired) Color(0xFFFF5252) else TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Market: ${result.marketPhase}", color = if (result.marketPhase == "LIVE") Color(0xFF4CAF50) else Color(0xFFFF5252), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Expiry: $expiryText", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Price to Beat: ${priceToBeat?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Basis: ${if (result.isProxyBasis) "proxy" else "venue"}", color = if (result.isProxyBasis) Color(0xFFFF5252) else TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = "Up %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                OutlinedTextField(
                    value = upText,
                    onValueChange = {
                        upText = it
                        pushState()
                    },
                    singleLine = true,
                    maxLines = 1,
                    // singleLine implies softWrap = false
                    modifier = Modifier.fillMaxWidth().widthIn(min = 72.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = "Down %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                OutlinedTextField(
                    value = downText,
                    onValueChange = {
                        downText = it
                        pushState()
                    },
                    singleLine = true,
                    maxLines = 1,
                    // singleLine implies softWrap = false
                    modifier = Modifier.fillMaxWidth().widthIn(min = 72.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Vig: ${result.overroundPct?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(
                text = "Up Edge: ${result.upEdge?.let { String.format(Locale.US, "%.3f", it) } ?: "N/A"}",
                color =
                    if (result.isRoundExpired) {
                        TextTertiary
                    } else if ((result.upEdge ?: 0.0) >= 0) {
                        Color(0xFF4CAF50)
                    } else {
                        Color(0xFFFF5252)
                    },
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = "Down Edge: ${result.downEdge?.let { String.format(Locale.US, "%.3f", it) } ?: "N/A"}",
                color =
                    if (result.isRoundExpired) {
                        TextTertiary
                    } else if ((result.downEdge ?: 0.0) >= 0) {
                        Color(0xFF4CAF50)
                    } else {
                        Color(0xFFFF5252)
                    },
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = "Stake (USDT)", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                OutlinedTextField(
                    value = stakeText,
                    onValueChange = {
                        stakeText = it
                        pushState()
                    },
                    singleLine = true,
                    maxLines = 1,
                    // singleLine implies softWrap = false
                    modifier = Modifier.fillMaxWidth().widthIn(min = 72.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = "Fee %", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                OutlinedTextField(
                    value = feeText,
                    onValueChange = {
                        feeText = it
                        pushState()
                    },
                    singleLine = true,
                    maxLines = 1,
                    // singleLine implies softWrap = false
                    modifier = Modifier.fillMaxWidth().widthIn(min = 72.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("1", "5", "10", "50").forEach { preset ->
                Text(
                    text = "$$preset",
                    color = BrandAccent,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier =
                        Modifier
                            .clickable {
                                stakeText = preset
                                pushState()
                            }.padding(horizontal = 4.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Est. Shares: ${result.estimatedShares?.let { String.format(Locale.US, "%.4f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "To Win (+$): ${result.potentialProfitUsd?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Break-Even %: ${result.breakEvenProb?.let { String.format(Locale.US, "%.2f", it * 100.0) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Order Type: Market", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Fee Mode: fee-inclusive", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text(text = "Trade Gate: $gateReason", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            if (result.isBasisRiskHigh) {
                Text(text = "BASIS RISK — NO TRADE", color = Color(0xFFFF5252), fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
        if (hasNextRound && onSwitchToNextRound != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSwitchToNextRound) {
                    Text(text = "Next round")
                }
            }
        }
    }
}
