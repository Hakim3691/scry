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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandNeural
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crosshair readout for the selected chart point or prediction row.
 *
 * A clean 2-column grid with human-readable labels. Times use the device's local
 * time zone, so the label matches the clock on the phone.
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
    val basisValue = aligned?.oracleBasisOffsetUsd
    val staleness = if (effectiveStale) "stale" else "fresh"
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    // Spot is shown in the hero row and in the chart callout pill, so the grid repeats it
    // only while scrubbing a settled (historical) row, where the live value is not the
    // value that was forecast.
    val cells =
        buildList {
            if (prediction.settled) {
                add(
                    ReadoutCell(
                        label = "Spot Price",
                        value = if (spotPrice > 0.0) Formatters.formatPrice5Dec(spotPrice) else "N/A",
                        hint = "Binance Spot price at the historical crosshair you are inspecting.",
                    ),
                )
            }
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
                    hint = "How far the live Spot price must move to reach the price to beat.",
                ),
            )
            // Chronos and Net edge already headline the Up / Down decision cards.
            add(
                ReadoutCell(
                    label = "Market Up / Down",
                    value =
                        marketImpliedUpProb?.let {
                            val downPercent =
                                marketImpliedDownProb?.let { it * 100.0 }
                                    ?: (1.0 - it).coerceAtLeast(0.0) * 100.0
                            String.format(
                                Locale.US,
                                "%.1f%% / %.1f%%",
                                it * 100.0,
                                downPercent,
                            )
                        } ?: "--",
                    color = if (marketImpliedUpProb != null) BrandNeural else TextTertiary,
                    hint = "Predict.fun market-implied odds, read from the live quote.",
                ),
            )
            add(
                ReadoutCell(
                    label = "Settlement Status",
                    value = settlement,
                    color = if (prediction.settled) TextPrimary else BrandAmber,
                    hint = "Pending until the round closes, then hit or miss.",
                ),
            )
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(BrandCard, RoundedCornerShape(8.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(8.dp))
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Crosshair readout: ${prediction.symbol} ${prediction.horizonId}",
                color = TextPrimary,
                fontSize = 10.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            Text(
                text = timeFmt.format(Date(prediction.targetTimestamp)),
                color = TextTertiary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
            )
        }
        // 2-column portrait grid with info tooltips.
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

private data class ReadoutCell(
    val label: String,
    val value: String,
    val hint: String,
    val color: androidx.compose.ui.graphics.Color = TextPrimary,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadoutValue(
    cell: ReadoutCell,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = cell.label,
                color = TextSecondary,
                fontSize = 9.sp,
                fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
                maxLines = 1,
            )
            val tooltipState = rememberTooltipState()
            TooltipBox(
                positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                tooltip = { PlainTooltip { Text(cell.hint) } },
                state = tooltipState,
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = cell.label,
                    tint = BrandAccent.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 3.dp).size(10.dp),
                )
            }
        }
        Text(
            text = cell.value,
            color = cell.color,
            fontSize = 10.sp,
            fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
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
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, modifier)

@Composable
fun selectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, modifier)

@Composable
fun CrosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, modifier)

@Composable
fun crosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, modifier)

@Composable
fun CrosshairReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, modifier)
