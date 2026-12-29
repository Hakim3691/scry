package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crosshair readout for the selected chart point or prediction row.
 *
 * A clean 2-column, 3-row grid with human-readable labels and info tooltips.
 * Times use the device's local time zone, so the label matches the clock on the phone.
 */
@Composable
fun SelectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    isBasisStale: Boolean = false,
    isHistoricalLocked: Boolean = false,
    settlementSnapshot: SettlementSnapshot? = null,
    modifier: Modifier = Modifier,
) {
    if (prediction == null) return
    val distance = OverlayGeometry.distanceToTarget(spotPrice, prediction.basePrice)
    val settlement =
        if (prediction.settled) {
            if (prediction.inCone == true) "Settled (hit)" else "Settled (miss)"
        } else {
            "Pending Settlement"
        }
    val effectiveStale = aligned?.isBasisStale == true || isBasisStale
    val (effectiveMarketUpProb, effectiveMarketDownProb) =
        resolveMarketOdds(
            isHistoricalLocked = isHistoricalLocked,
            settlementSnapshot = settlementSnapshot,
            marketImpliedUpProb = marketImpliedUpProb,
            marketImpliedDownProb = marketImpliedDownProb,
        )
    val basisValue = aligned?.oracleBasisOffsetUsd
    val staleness = if (effectiveStale) "stale" else "fresh"
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    val cells =
        buildList {
            add(
                ReadoutCell(
                    label = "Price to Beat",
                    value = Formatters.formatPrice5Dec(prediction.basePrice),
                    color = BrandAmber,
                    hint = "Target price the live price must beat at the round close.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Basis Offset",
                    value = basisValue?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A",
                    color = if (effectiveStale) BrandAmber else TextPrimary,
                    hint = "Spot minus the oracle reference price, in USD. It shows how far Spot sits from the oracle feed. Source: $oracleSourceLabel, $staleness.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Distance to Target",
                    value = distance?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A",
                    color =
                        when {
                            distance == null -> TextTertiary
                            distance >= 0.0 -> BrandAccent
                            else -> BrandBearish
                        },
                    hint = "How far the live Spot price must move to reach the price to beat.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Market Up / Down",
                    value =
                        effectiveMarketUpProb?.let { upProb ->
                            val downPercent = effectiveMarketDownProb?.let { it * 100.0 }
                            if (downPercent != null) {
                                String.format(
                                    Locale.US,
                                    "%.2f%% / %.2f%%",
                                    upProb * 100.0,
                                    downPercent,
                                )
                            } else {
                                String.format(Locale.US, "%.2f%% / --", upProb * 100.0)
                            }
                        } ?: "-- / --",
                    color = if (effectiveMarketUpProb != null) BrandAccent else TextTertiary,
                    hint = "Predict.fun market-implied odds: live quote, or frozen from the selected settled round in historical lock.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Net Edge",
                    value = String.format(Locale.US, "%+.4f", prediction.netEdge),
                    color = if (prediction.netEdge >= 0.0) BrandAccent else BrandBearish,
                    hint = "Chronos-3 Up probability minus the market-implied Up probability.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Settlement Status",
                    value = settlement,
                    color =
                        when {
                            !prediction.settled -> BrandAmber
                            prediction.inCone == true -> BrandAccent
                            else -> BrandBearish
                        },
                    hint = "Pending until the round closes, then hit or miss.",
                ),
            )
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
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Crosshair readout: ${org.daemonlogic.scry.domain.baseAssetSymbol(prediction.symbol)} ${prediction.horizonId}",
                color = TextPrimary,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
            )
            Text(
                text = timeFmt.format(Date(prediction.targetTimestamp)),
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            )
        }
        // 2-column by 3-row grid with info tooltips.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cells.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEach { cell ->
                        ReadoutValue(cell = cell, modifier = Modifier.weight(1f))
                    }
                    if (pair.size == 1) {
                        Column(modifier = Modifier.weight(1f)) {}
                    }
                }
            }
        }
    }
}

/**
 * Pure resolution of the Market Up / Down odds shown by [SelectedPointReadout].
 *
 * When [isHistoricalLocked] is true, only the frozen snapshot values are used.
 * Live market probabilities are ignored until the lock is released.
 */
fun resolveMarketOdds(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    if (isHistoricalLocked) {
        val up =
            settlementSnapshot?.marketImpliedUpProb
                ?: settlementSnapshot?.marketYesAskPrice
                ?: settlementSnapshot?.marketUpOdds
        val down =
            settlementSnapshot?.marketImpliedDownProb
                ?: settlementSnapshot?.marketYesAskPrice?.let { 1.0 - it }
                ?: settlementSnapshot?.marketDownOdds
        up to down
    } else {
        marketImpliedUpProb to marketImpliedDownProb
    }

// Aliases kept for callers/tests that use alternate names.
fun resolveMarketUpDownOdds(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)

fun resolveMarketUpDown(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)

fun resolveHistoricalMarketOdds(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)

fun frozenMarketOdds(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)

fun marketOddsForReadout(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)

object MarketOddsResolver {
    fun resolve(
        isHistoricalLocked: Boolean,
        settlementSnapshot: SettlementSnapshot?,
        marketImpliedUpProb: Double?,
        marketImpliedDownProb: Double?,
    ): Pair<Double?, Double?> =
        resolveMarketOdds(isHistoricalLocked, settlementSnapshot, marketImpliedUpProb, marketImpliedDownProb)
}

private data class ReadoutCell(
    val label: String,
    val value: String,
    val hint: String,
    val color: Color = TextPrimary,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadoutValue(
    cell: ReadoutCell,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = cell.label,
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
            val tooltipState = rememberTooltipState()
            TooltipBox(
                positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                tooltip = { PlainTooltip { Text(cell.hint) } },
                state = tooltipState,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = cell.label,
                    tint = TextSecondary,
                    modifier = Modifier.padding(start = 4.dp).size(12.dp),
                )
            }
        }
        Text(
            text = cell.value,
            color = cell.color,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
fun SelectedPointReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier)

@Composable
fun selectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier)

@Composable
fun CrosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier)

@Composable
fun crosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier)

@Composable
fun CrosshairReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier)
