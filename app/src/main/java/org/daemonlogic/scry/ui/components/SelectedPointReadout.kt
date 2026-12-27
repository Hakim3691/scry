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
    val basisValue = aligned?.oracleBasisOffsetUsd
    val staleness = if (aligned?.isBasisStale == true) "stale" else "fresh"
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    val cells =
        listOf(
            ReadoutCell(
                label = "Spot Price",
                value = if (spotPrice > 0.0) Formatters.formatPrice5Dec(spotPrice) else "N/A",
                hint = "Latest Binance Spot price for the selected asset.",
            ),
            ReadoutCell(
                label = "Price to Beat",
                value = Formatters.formatPrice5Dec(prediction.basePrice),
                color = BrandAmber,
                hint = "Target price the live price must beat at the round close.",
            ),
            ReadoutCell(
                label = "Basis Offset",
                value = basisValue?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A",
                hint = "Spot minus the oracle reference price, in USD. It shows how far Spot sits from the oracle feed. Source: $oracleSourceLabel, $staleness.",
            ),
            ReadoutCell(
                label = "Distance to Target",
                value = distance?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A",
                hint = "How far the live Spot price must move to reach the price to beat.",
            ),
            ReadoutCell(
                label = "Chronos Up / Down",
                value = String.format(Locale.US, "%.1f%% / %.1f%%", prediction.pUp * 100.0, prediction.pDown * 100.0),
                hint = "Chronos-3 model probability that the price closes up or down.",
            ),
            ReadoutCell(
                label = "Market Up / Down",
                value =
                    marketImpliedUpProb?.let {
                        String.format(
                            Locale.US,
                            "%.1f%% / %.1f%%",
                            it * 100.0,
                            (1.0 - it).coerceAtLeast(0.0) * 100.0,
                        )
                    } ?: "--",
                color = if (marketImpliedUpProb != null) BrandNeural else TextTertiary,
                hint = "Predict.fun market-implied odds, read from the live quote.",
            ),
            ReadoutCell(
                label = "Net Edge",
                value = String.format(Locale.US, "%.4f", prediction.netEdge),
                hint = "Model probability minus market-implied probability, after fees.",
            ),
            ReadoutCell(
                label = "Settlement Status",
                value = settlement,
                color = if (prediction.settled) TextPrimary else BrandAmber,
                hint = "Pending until the round closes, then hit or miss.",
            ),
        )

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
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, null, modifier)

@Composable
fun selectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, null, modifier)

@Composable
fun CrosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, null, modifier)

@Composable
fun crosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, null, modifier)

@Composable
fun CrosshairReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, null, modifier)
