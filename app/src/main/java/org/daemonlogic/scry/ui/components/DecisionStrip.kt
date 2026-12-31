package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.domain.decision.DecisionStripCalculator
import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.domain.validMarketOddsOrNull
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.SpaceGrotesk
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerHigh
import org.daemonlogic.scry.ui.theme.SurfaceContainerTone
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.util.Locale

/**
 * Live/pending fallback precedence for the decision strip:
 * valid live snapshot -> last recorded non-synthetic row quote -> unbound nulls.
 */
internal fun resolveDecisionStripMarketOdds(
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
    marketYesAskPrice: Double?,
): Pair<Double?, Double?> {
    // A live quote needs both sides. A single-sided live frame is not LIVE odds; keep
    // the recorded row quote (shown as stale) or stay unbound.
    val liveUp = marketImpliedUpProb.validMarketOddsOrNull()
    val liveDown = marketImpliedDownProb.validMarketOddsOrNull()
    if (liveUp != null && liveDown != null) return liveUp to liveDown
    return resolveObservedMarketOdds(marketYesAskPrice, null)
}

/** Read-only Up / Down decision card: Scry probability against Predict.fun market odds. */
@Composable
fun DecisionStrip(
    symbol: String,
    horizon: String,
    priceToBeat: Double?,
    spotDeltaToTargetUsd: Double?,
    oracleBasisOffsetUsd: Double?,
    marketYesAskPrice: Double? = null,
    isBasisStale: Boolean,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    pUp: Double = 0.0,
    pDown: Double = 0.0,
    gateReason: String = "",
    roundStartMs: Long = 0L,
    roundEndMs: Long = 0L,
    isSettled: Boolean = false,
    clockOffsetMs: Long = 0L,
    hasNextRound: Boolean = false,
    onSwitchToNextRound: (() -> Unit)? = null,
    marketStatus: String? = null,
    marketConnected: Boolean = false,
    /** Up/Down (directional) hit counts for the Up/Down decision panel. */
    upDownHitCount: Int = 0,
    upDownTotal: Int = 0,
    upDownHitRate: Double? = null,
    /** Settled Binance-fallback rounds excluded from the Predict.fun directional counter. */
    upDownFallbackTotal: Int = 0,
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
            marketYesAskPrice = marketYesAskPrice ?: 0.0,
            oracleSource = oracleSourceLabel,
            isBasisStale = isBasisStale,
            oracleBasisOffsetUsd = oracleBasisOffsetUsd,
            spotDeltaToTargetUsd = spotDeltaToTargetUsd,
            clockOffsetMs = clockOffsetMs,
            isSettled = isSettled,
        )

    // Live/pending precedence: live quote -> last recorded real row quote -> unbound --.
    val liveMarketOdds =
        if (marketImpliedUpProb.validMarketOddsOrNull() != null &&
            marketImpliedDownProb.validMarketOddsOrNull() != null
        ) {
            marketImpliedUpProb to marketImpliedDownProb
        } else {
            null to null
        }
    val usingLiveOdds = liveMarketOdds.first != null && liveMarketOdds.second != null
    val (effectiveMarketUpProb, effectiveMarketDownProb) =
        resolveDecisionStripMarketOdds(
            marketImpliedUpProb = marketImpliedUpProb,
            marketImpliedDownProb = marketImpliedDownProb,
            marketYesAskPrice = marketYesAskPrice,
        )
    val marketDegraded = !marketConnected && !marketStatus.isNullOrBlank()
    val quoteIsStale = effectiveMarketUpProb != null && (!usingLiveOdds || marketDegraded)

    val storedGateText = friendlyGateReason(gateReason.ifBlank { result.guardrailReason })
    // A high basis guardrail is a no-trade condition. Never show `Ready` while the
    // basis warning says no trade; use the guardrail reason as the gate copy.
    val gateText =
        if (result.isBasisRiskHigh && storedGateText == "Ready") {
            friendlyGateReason(result.guardrailReason)
        } else {
            storedGateText
        }
    val gateReady = gateText == "Ready"
    val favoredUp = gateReady && (result.bestSide == "UP" || (result.bestSide == "NONE" && pUp >= pDown))
    val marketLabel = if (marketConnected) "LIVE" else marketStatusLabel(marketStatus)
    val marketColor =
        when {
            marketConnected -> BrandAccent
            marketStatus == "MISSING_API_KEY" || marketStatus == "AUTH_ERROR" -> BrandBearish
            marketStatus != null -> BrandAmber
            else -> TextTertiary
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(BrandCard, RoundedCornerShape(16.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DirectionTile(
                label = "Up",
                up = true,
                percent = pUp * 100.0,
                marketPercent = effectiveMarketUpProb?.let { it * 100.0 },
                marketStale = quoteIsStale,
                accent = BrandBullish,
                highlighted = gateReady && favoredUp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            DirectionTile(
                label = "Down",
                up = false,
                percent = pDown * 100.0,
                marketPercent =
                    effectiveMarketDownProb?.let { it * 100.0 },
                marketStale = quoteIsStale,
                accent = BrandBearish,
                highlighted = gateReady && !favoredUp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Trade Gate: $gateText",
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Market: $marketLabel",
                color = marketColor,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }

        val upDownHitText =
            if (upDownTotal <= 0) {
                "Dir: -- (0/0)"
            } else {
                val rate = upDownHitRate ?: (upDownHitCount.toDouble() / upDownTotal * 100.0)
                "Dir: ${String.format(Locale.US, "%.1f", rate)}% ($upDownHitCount/$upDownTotal)"
            }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = upDownHitText,
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
            if (result.isBasisRiskHigh || result.isProxyBasis) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (result.isBasisRiskHigh) {
                        Text(
                            text = basisRiskIndicatorCopy(result.guardrailReason),
                            color = BrandBearish,
                            fontSize = 10.sp,
                            fontFamily = SpaceMono,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (result.isProxyBasis) {
                        Text(
                            text = "Proxy price used",
                            color = BrandBearish,
                            fontSize = 10.sp,
                            fontFamily = SpaceMono,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        // Surface the directional counter rule: Predict.fun venue rounds only.
        // Binance-fallback rounds are excluded and shown here when any exist.
        Text(
            text =
                if (upDownFallbackTotal > 0) {
                    "Dir: venue rounds only \u00b7 $upDownFallbackTotal fallback excluded"
                } else {
                    "Dir: venue rounds only (Binance fallback excluded)"
                },
            color = TextTertiary,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DirectionTile(
    label: String,
    up: Boolean,
    percent: Double,
    marketPercent: Double?,
    marketStale: Boolean,
    accent: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val background = if (highlighted) SurfaceContainerHigh else SurfaceContainerTone
    val borderColor = if (highlighted) accent else BrandBorder
    val borderWidth = if (highlighted) 2.dp else 1.dp
    val iconColor = if (highlighted) accent else TextSecondary
    val labelColor = if (highlighted) accent else TextPrimary
    val marketColor = if (highlighted) accent else TextSecondary

    Column(
        modifier =
            modifier
                .background(background, shape)
                .border(borderWidth, borderColor, shape)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = if (up) Icons.AutoMirrored.Outlined.TrendingUp else Icons.AutoMirrored.Outlined.TrendingDown,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = labelColor,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = String.format(Locale.US, "%.2f%%", percent),
            color = TextPrimary,
            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text =
                when {
                    marketPercent == null -> "Market --"
                    marketStale -> "Stale ${MarketOddsFormatter.format(marketPercent)}%"
                    else -> "Market ${MarketOddsFormatter.format(marketPercent)}%"
                },
            color = marketColor,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false,
        )
    }
}
