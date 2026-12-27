package org.daemonlogic.scry.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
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

/** Readout for the currently selected chart point / prediction row. */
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
    val basisSource = aligned?.oracleSource?.name ?: oracleSourceLabel
    val staleness = if (aligned?.isBasisStale == true) "stale" else "fresh"
    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val lines =
        listOf(
            "Crosshair readout: ${prediction.symbol} ${prediction.horizonLabel}",
            "Timestamp: ${timeFmt.format(Date(prediction.targetTimestamp))}",
            "Binance Spot price: ${Formatters.formatPrice5Dec(spotPrice)}",
            "Distance to target: ${distance?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"}",
            "pUp: ${String.format(Locale.US, "%.2f", prediction.pUp)}  pDown: ${String.format(Locale.US, "%.2f", prediction.pDown)}",
            "Yes ask: ${prediction.marketYesAskPrice?.let { String.format(Locale.US, "%.4f", it) } ?: "N/A"}",
            "Net edge: ${String.format(Locale.US, "%.4f", prediction.netEdge)}",
            "Oracle Basis: ${basisValue?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"} (spot - oracleReference) · $basisSource · $staleness",
            "Gate reason: ${prediction.gateReason.ifBlank { "--" }}",
            "Settlement: $settlement",
        )

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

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
            text = lines.first(),
            color = TextPrimary,
            fontSize = 10.sp,
            fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        // Compact 2-column grid (portrait and landscape).
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                lines.drop(1).take(lines.size / 2).forEach { line ->
                    Text(text = line, color = TextSecondary, fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                lines.drop(1 + lines.size / 2).forEach { line ->
                    Text(text = line, color = TextSecondary, fontSize = 9.sp, fontFamily = org.daemonlogic.scry.ui.theme.SpaceMono, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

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
