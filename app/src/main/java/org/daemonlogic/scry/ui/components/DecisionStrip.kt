package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.domain.decision.DecisionStripCalculator
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.util.Locale

/** Read-only Binance-inspired Up/Down decision strip. */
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
    marketImpliedUpProb: Double? = null,
    pUp: Double = 0.0,
    pDown: Double = 0.0,
    gateReason: String = "",
    roundStartMs: Long = 0L,
    roundEndMs: Long = 0L,
    isSettled: Boolean = false,
    clockOffsetMs: Long = 0L,
    hasNextRound: Boolean = false,
    onSwitchToNextRound: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val result =
        DecisionStripCalculator.calculate(
            roundStartMs = roundStartMs,
            roundEndMs = roundEndMs,
            nowMs = System.currentTimeMillis(),
            impliedUp = 0.0,
            impliedDown = 0.0,
            pUp = pUp,
            pDown = pDown,
            stakeUsd = 0.0,
            feeRate = 0.0,
            askPrice = 0.0,
            marketYesAskPrice = marketYesAskPrice,
            oracleSource = oracleSourceLabel,
            isBasisStale = isBasisStale,
            oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            spotDeltaToTargetUsd = spotDeltaToTargetUsd,
            clockOffsetMs = clockOffsetMs,
            isSettled = isSettled,
        )

    val favoredUp = result.bestSide == "UP" || (result.bestSide == "NONE" && pUp >= pDown)
    val upColor = if (favoredUp) BrandBullish else TextSecondary
    val downColor = if (favoredUp) TextSecondary else BrandBearish
    val gateText = gateReason.ifBlank { result.guardrailReason }
    val tradeGateText = if (gateText.isBlank()) "TRADE" else gateText

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(org.daemonlogic.scry.ui.theme.BrandSurface, RoundedCornerShape(10.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Round: ${result.roundWindow}", color = TextPrimary, fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false)
            Text(text = "Countdown: ${result.countdown}", color = if (result.isNearExpiry || result.isRoundExpired) Color(0xFFFF5252) else TextSecondary, fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false)
            Text(text = "Market: ${result.marketPhase}", color = if (result.marketPhase == "LIVE") Color(0xFF4CAF50) else Color(0xFFFF5252), fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UpDownCard(
                label = "Up",
                percent = pUp * 100.0,
                color = upColor,
                highlighted = favoredUp,
                modifier = Modifier.weight(1f),
            )
            UpDownCard(
                label = "Down",
                percent = pDown * 100.0,
                color = downColor,
                highlighted = !favoredUp,
                modifier = Modifier.weight(1f),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Market Up: ${marketImpliedUpProb?.let { String.format(Locale.US, "%.1f", it * 100.0) + "%" } ?: "--"}",
                color = if (marketImpliedUpProb != null) org.daemonlogic.scry.ui.theme.BrandNeural else TextTertiary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "Chronos-3 Up: ${String.format(Locale.US, "%.1f", pUp * 100.0)}%",
                color = TextSecondary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
            )
            val edgePoints = marketImpliedUpProb?.let { (it - pUp) * 100.0 }
            Text(
                text = "Edge: ${edgePoints?.let { String.format(Locale.US, "%+.1f", it) + "pp" } ?: "--"}",
                color =
                    when {
                        edgePoints == null -> TextTertiary
                        edgePoints >= 0.0 -> BrandBullish
                        else -> BrandBearish
                    },
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
                softWrap = false,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Trade Gate: $tradeGateText", color = TextSecondary, fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false)
            if (result.isBasisRiskHigh) {
                Text(text = "BASIS RISK — NO TRADE", color = Color(0xFFFF5252), fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            if (result.isProxyBasis) {
                Text(text = "Basis: proxy", color = Color(0xFFFF5252), fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false)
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

@Composable
private fun UpDownCard(
    label: String,
    percent: Double,
    color: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .background(if (highlighted) color.copy(alpha = 0.18f) else org.daemonlogic.scry.ui.theme.BrandCard, RoundedCornerShape(8.dp))
                .border(if (highlighted) 2.dp else 1.dp, if (highlighted) color else BrandBorder, RoundedCornerShape(8.dp))
                .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = label, color = color, fontSize = 10.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(text = String.format(Locale.US, "%.2f", percent) + "%", color = TextPrimary, fontSize = 16.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}
// singleLine = true
