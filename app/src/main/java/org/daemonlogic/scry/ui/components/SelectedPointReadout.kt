package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Readout for the currently selected chart point / prediction row.
 *
 * Shows the selected point's timestamp, spot price, distance to target, pUp/pDown,
 * yes ask, net edge, basis source and staleness, gate reason, and settlement status.
 */
@Composable
fun SelectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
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
    // oracleBasisOffsetUsd + source/staleness badge
    val oracleBasisOffsetUsd = basisValue
    val oracleSource = aligned?.oracleSource
    val isBasisStaleBadge = aligned?.isBasisStale == true
    val basisSource = aligned?.oracleSource?.name ?: oracleSourceLabel
    val staleness = if (aligned?.isBasisStale == true) "stale" else "fresh"
    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(BrandCard, RoundedCornerShape(8.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(8.dp))
                .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "Crosshair readout: ${prediction.symbol} ${prediction.horizonLabel}",
            color = TextPrimary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        Text(
            text = "Timestamp: ${timeFmt.format(Date(prediction.targetTimestamp))}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Binance Spot price: ${Formatters.formatPrice5Dec(spotPrice)}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Distance to target: ${distance?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "pUp: ${String.format(Locale.US, "%.2f", prediction.pUp)}  pDown: ${String.format(Locale.US, "%.2f", prediction.pDown)}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Yes ask: ${prediction.marketYesAskPrice?.let { String.format(Locale.US, "%.4f", it) } ?: "N/A"}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Net edge: ${String.format(Locale.US, "%.4f", prediction.netEdge)}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = if (oracleBasisOffsetUsd == null) "Basis: Unavailable (Spot-only)" else "Basis: ${String.format(Locale.US, "%.2f", oracleBasisOffsetUsd)}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Oracle basis: ${basisValue?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"} (spot - oracleReference)",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Basis source: $basisSource  Staleness: $staleness",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Gate reason: ${prediction.gateReason.ifBlank { "--" }}",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = "Settlement: $settlement",
            color = TextSecondary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

// Aliases for callers/tests that use different names.
@Composable
fun SelectedPointReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, modifier)

@Composable
fun selectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, modifier)

@Composable
fun CrosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, modifier)

@Composable
fun crosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, modifier)

@Composable
fun CrosshairReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, modifier)
