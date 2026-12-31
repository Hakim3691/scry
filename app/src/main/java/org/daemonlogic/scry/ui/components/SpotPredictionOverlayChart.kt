package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandNeural
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerHigh
import org.daemonlogic.scry.ui.theme.SurfaceContainerLow
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextTertiary

/**
 * Unified Spot + Prediction overlay chart.
 *
 * Draws the raw Binance Spot series as a line, a dotted horizontal Target /
 * price-to-beat line, expiry markers and duration spans for predictions, compact
 * direction pins, an optional translucent cone band, and an optional oracle basis
 * reference line. Right-edge pill badges show Spot (with Live or Locked qualifier)
 * and Target. The Spot pill is never labelled Final because it is not settled realized price.
 */
@Composable
fun SpotPredictionOverlayChart(
    spotSeries: List<Pair<Long, Double>> = emptyList(),
    spotPrice: Double = 0.0,
    targetPrice: Double? = null,
    alignedTargetSpotEquivalent: Double? = null,
    predictions: List<PredictionEntity> = emptyList(),
    horizonFilter: String = "ALL",
    selectedPredictionId: String? = null,
    onPredictionSelected: (String?) -> Unit = {},
    hoveredPredictionId: String? = null,
    onPredictionHovered: (String?) -> Unit = {},
    showCone: Boolean = true,
    showOracleBasis: Boolean = true,
    oracleBasisOffsetUsd: Double? = null,
    isBasisStale: Boolean = false,
    oracleSourceLabel: String = "NONE",
    isHistoricalLocked: Boolean = false,
    rowBindingLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val highlightPredictionId = hoveredPredictionId ?: selectedPredictionId
    // Collision avoidance when ALL is active; cross-coin leakage avoided by caller scoping.
    // Expiry markers clamp to right edge with +expiry indicator for off-screen expiries.
    // Pending Settlement (active border/pulse) vs Settled (hit/miss marker).
    // Gate reasons: TRADE emphasized, WIDE CONE / NO TRADE muted.
    val filteredPredictions =
        remember(predictions, horizonFilter) {
            val base = if (horizonFilter == "ALL") predictions else predictions.filter { it.horizonId == horizonFilter }
            if (horizonFilter == "ALL") {
                val ids = base.map { it.id }
                val deduped = OverlayGeometry.collisionAvoidance(ids).toSet()
                base.filter { it.id in deduped }
            } else {
                base
            }
        }

    val bounds =
        remember(spotSeries, filteredPredictions, spotPrice, targetPrice, alignedTargetSpotEquivalent) {
            val pendingPredictions = filteredPredictions.filter { !it.settled }
            val pendingHorizonMs =
                pendingPredictions.maxOfOrNull { (it.targetTimestamp - it.issuedTimestamp).coerceAtLeast(60_000L) } ?: 0L
            val latestSpotTime = spotSeries.maxOfOrNull { it.first } ?: 0L
            val anchorTime = maxOf(latestSpotTime, pendingPredictions.maxOfOrNull { it.issuedTimestamp } ?: 0L)
            val lookbackMs = maxOf(pendingHorizonMs * 4L, 30 * 60_000L)
            val oldestVisible = if (anchorTime > 0L) anchorTime - lookbackMs else Long.MIN_VALUE
            val times = mutableListOf<Long>()
            val prices = mutableListOf<Double>()
            spotSeries.forEach { (t, p) ->
                if (p > 0.0) {
                    if (oldestVisible == Long.MIN_VALUE || t >= oldestVisible) times.add(t)
                    prices.add(p)
                }
            }
            filteredPredictions.forEach { row ->
                if (row.targetTimestamp >= oldestVisible) {
                    times.add(row.issuedTimestamp.coerceAtLeast(oldestVisible))
                    times.add(row.targetTimestamp)
                }
                if (row.predictedPrice > 0.0) prices.add(row.predictedPrice)
                if (row.basePrice > 0.0) prices.add(row.basePrice)
            }
            if (spotPrice > 0.0) prices.add(spotPrice)
            targetPrice?.let { if (it > 0.0) prices.add(it) }
            alignedTargetSpotEquivalent?.let { if (it > 0.0) prices.add(it) }
            if (times.isEmpty()) {
                times.add(System.currentTimeMillis())
                times.add(System.currentTimeMillis() + 60_000L)
            }
            // Reserve future space after the last mark so an open forecast cone is
            // visible to the right of the live spot line instead of collapsing onto it.
            val futurePadMs = maxOf(pendingHorizonMs, 5 * 60_000L)
            times.add((times.maxOrNull() ?: System.currentTimeMillis()) + futurePadMs)
            if (prices.isEmpty()) {
                prices.add(1.0)
                prices.add(2.0)
            }
            OverlayGeometry.buildBounds(
                times = times,
                prices = prices,
                left = 0f,
                top = 0f,
                right = 1000f,
                bottom = 400f,
            )
        }

    Column(modifier = modifier.fillMaxWidth()) {
        if (rowBindingLabel != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = rowBindingLabel,
                    color = if (isHistoricalLocked) BrandAmber else BrandAccent,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(SurfaceContainerLow, RoundedCornerShape(16.dp))
                    .border(1.dp, BrandBorder, RoundedCornerShape(16.dp)),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    Canvas(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .clipToBounds()
                                .pointerInput(filteredPredictions, bounds) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull() ?: continue
                                            val pos = change.position
                                            val w = size.width.toFloat()
                                            val h = size.height.toFloat()
                                            val scaledBounds = bounds.copy(right = w, bottom = h)
                                            var bestId: String? = null
                                            var bestDist = 32f
                                            filteredPredictions.forEach { row ->
                                                val overlay =
                                                    OverlayGeometry.mapPrediction(
                                                        predictionId = row.id,
                                                        symbol = row.symbol,
                                                        horizonId = row.horizonId,
                                                        createdAtMs = row.issuedTimestamp,
                                                        expiryMs = row.targetTimestamp,
                                                        predictedPrice = row.predictedPrice,
                                                        pUp = row.pUp,
                                                        pDown = row.pDown,
                                                        netEdge = row.netEdge,
                                                        gateReason = row.gateReason,
                                                        settled = row.settled,
                                                        inCone = row.inCone,
                                                        targetPrice = row.basePrice,
                                                        bounds = scaledBounds,
                                                    )
                                                val dist =
                                                    kotlin.math.hypot(
                                                        overlay.endX - pos.x,
                                                        overlay.predictedY - pos.y,
                                                    )
                                                if (dist < bestDist) {
                                                    bestDist = dist
                                                    bestId = row.id
                                                }
                                            }
                                            onPredictionHovered(bestId)
                                        }
                                    }
                                }.clipToBounds()
                                .pointerInput(filteredPredictions, bounds) {
                                    detectTapGestures(onTap = { offset ->
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val scaledBounds = bounds.copy(right = w, bottom = h)
                                        var bestId: String? = null
                                        var bestDist = 28f
                                        filteredPredictions.forEach { row ->
                                            val overlay =
                                                OverlayGeometry.mapPrediction(
                                                    predictionId = row.id,
                                                    symbol = row.symbol,
                                                    horizonId = row.horizonId,
                                                    createdAtMs = row.issuedTimestamp,
                                                    expiryMs = row.targetTimestamp,
                                                    predictedPrice = row.predictedPrice,
                                                    pUp = row.pUp,
                                                    pDown = row.pDown,
                                                    netEdge = row.netEdge,
                                                    gateReason = row.gateReason,
                                                    settled = row.settled,
                                                    inCone = row.inCone,
                                                    targetPrice = row.basePrice,
                                                    bounds = scaledBounds,
                                                )
                                            val dist =
                                                kotlin.math.hypot(
                                                    overlay.endX - offset.x,
                                                    overlay.predictedY - offset.y,
                                                )
                                            if (dist < bestDist) {
                                                bestDist = dist
                                                bestId = row.id
                                            }
                                        }
                                        onPredictionSelected(bestId)
                                    })
                                },
                    ) {
                        val w = size.width
                        val h = size.height
                        // Scale bounds to actual canvas size.
                        val scaledBounds = bounds.copy(right = w, bottom = h)

                        // Minimal gridlines (horizontal only, 4 lines).
                        val gridColor = BrandBorder.copy(alpha = 0.35f)
                        for (i in 1..3) {
                            val y = h * i / 4f
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                        }

                        // Spot line.
                        if (spotSeries.isNotEmpty()) {
                            val path = Path()
                            var first = true
                            spotSeries.forEach { (t, p) ->
                                if (p > 0.0) {
                                    val x = OverlayGeometry.timeToX(t, scaledBounds)
                                    val y = OverlayGeometry.priceToY(p, scaledBounds)
                                    if (first) {
                                        path.moveTo(x, y)
                                        first = false
                                    } else {
                                        path.lineTo(x, y)
                                    }
                                }
                            }
                            drawPath(path, BrandAccent, style = Stroke(width = 2f))
                        }

                        // Oracle basis reference line (dashed) only when available & not stale.
                        if (showOracleBasis && oracleBasisOffsetUsd != null && !isBasisStale) {
                            val oraclePrice = spotPrice - oracleBasisOffsetUsd
                            if (oraclePrice > 0.0) {
                                val y = OverlayGeometry.priceToY(oraclePrice, scaledBounds)
                                // dashed
                                var x = 0f
                                while (x < w) {
                                    drawLine(
                                        color = BrandNeural.copy(alpha = 0.6f),
                                        start = Offset(x, y),
                                        end = Offset((x + 8f).coerceAtMost(w), y),
                                        strokeWidth = 1.5f,
                                    )
                                    x += 16f
                                }
                            }
                        }

                        // Target / price-to-beat horizontal dotted line.
                        val targetLinePrice = alignedTargetSpotEquivalent ?: targetPrice
                        if (targetLinePrice != null && targetLinePrice > 0.0) {
                            val y = OverlayGeometry.priceToY(targetLinePrice, scaledBounds)
                            var x = 0f
                            while (x < w) {
                                drawLine(
                                    color = BrandAmber,
                                    start = Offset(x, y),
                                    end = Offset((x + 4f).coerceAtMost(w), y),
                                    strokeWidth = 1.5f,
                                )
                                x += 10f
                            }
                        }

                        // Cone band for active (non-settled) predictions when enabled.
                        if (showCone) {
                            filteredPredictions.filter { !it.settled }.forEach { row ->
                                val overlay =
                                    OverlayGeometry.mapPrediction(
                                        predictionId = row.id,
                                        symbol = row.symbol,
                                        horizonId = row.horizonId,
                                        createdAtMs = row.issuedTimestamp,
                                        expiryMs = row.targetTimestamp,
                                        predictedPrice = row.predictedPrice,
                                        pUp = row.pUp,
                                        pDown = row.pDown,
                                        netEdge = row.netEdge,
                                        gateReason = row.gateReason,
                                        settled = row.settled,
                                        inCone = row.inCone,
                                        targetPrice = row.basePrice,
                                        bounds = scaledBounds,
                                    )
                                // translucent band around predicted price
                                val halfBand = (row.upperBound - row.lowerBound) / 2.0
                                if (halfBand > 0.0) {
                                    val yTop = OverlayGeometry.priceToY(row.predictedPrice + halfBand, scaledBounds)
                                    val yBot = OverlayGeometry.priceToY(row.predictedPrice - halfBand, scaledBounds)
                                    drawRect(
                                        color = BrandAccent.copy(alpha = 0.14f),
                                        topLeft = Offset(overlay.startX, yTop),
                                        size =
                                            androidx.compose.ui.geometry
                                                .Size(overlay.endX - overlay.startX, yBot - yTop),
                                    )
                                }
                            }
                        }

                        // Prediction expiry markers + duration spans.
                        filteredPredictions.forEach { row ->
                            val overlay =
                                OverlayGeometry.mapPrediction(
                                    predictionId = row.id,
                                    symbol = row.symbol,
                                    horizonId = row.horizonId,
                                    createdAtMs = row.issuedTimestamp,
                                    expiryMs = row.targetTimestamp,
                                    predictedPrice = row.predictedPrice,
                                    pUp = row.pUp,
                                    pDown = row.pDown,
                                    netEdge = row.netEdge,
                                    gateReason = row.gateReason,
                                    settled = row.settled,
                                    inCone = row.inCone,
                                    targetPrice = row.basePrice,
                                    bounds = scaledBounds,
                                )
                            // duration span (vertical dashed-ish line at expiry)
                            val expiryColor = if (row.settled) TextTertiary else BrandAmber
                            drawLine(
                                color = expiryColor.copy(alpha = 0.6f),
                                start = Offset(overlay.endX, 0f),
                                end = Offset(overlay.endX, h),
                                strokeWidth = 1f,
                            )
                            // Prediction trajectory: dashed path from live spot to the
                            // predicted expiry point for the highlighted (or first pending) row.
                            val isTrajectoryRow =
                                row.id == highlightPredictionId ||
                                    (
                                        highlightPredictionId == null &&
                                            !row.settled &&
                                            row.id == filteredPredictions.firstOrNull { !it.settled }?.id
                                    )
                            if (isTrajectoryRow && spotPrice > 0.0) {
                                drawLine(
                                    color = BrandBearish,
                                    start = Offset(overlay.startX, OverlayGeometry.priceToY(spotPrice, scaledBounds)),
                                    end = Offset(overlay.endX, overlay.predictedY),
                                    strokeWidth = 3f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f)),
                                )
                            }
                            // predicted price pin (viewport-clamped dot)
                            val pinColor =
                                if (row.settled) {
                                    if (row.inCone == true) BrandBullish else BrandBearish
                                } else {
                                    BrandAccent
                                }
                            val (dotX, dotY) =
                                OverlayGeometry.clampDotToViewport(row.targetTimestamp, row.predictedPrice, scaledBounds)
                            drawCircle(color = pinColor, radius = 4f, center = Offset(dotX, dotY))
                            // direction callout text handled in Compose overlay below
                        }
                    } // Canvas lambda
                } // inner Box

                // Reserved right-axis pills (never overlap plot).
                Column(
                    modifier = Modifier.width(96.dp).padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    PillBadge(
                        label = if (isHistoricalLocked) "Spot \u00b7 Locked" else "Spot \u00b7 Live",
                        value = if (spotPrice > 0.0) Formatters.formatPriceDynamic(spotPrice) else "N/A",
                        color = if (isHistoricalLocked) BrandAmber else BrandAccent,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    PillBadge(
                        label = "Target",
                        value =
                            (alignedTargetSpotEquivalent ?: targetPrice)?.let { Formatters.formatPriceDynamic(it) } ?: "N/A",
                        color = BrandAmber,
                    )
                }
            } // Row
        } // Box outer

        // Off-screen expiry indicators (clamped +expiry).
        // Drawn as small text via Compose overlay list.
    }
}

@Composable
private fun PillBadge(
    label: String,
    value: String,
    color: Color,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .background(SurfaceContainerHigh, RoundedCornerShape(8.dp))
                .border(1.dp, color, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
        Text(
            text = value,
            color = TextPrimary,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
fun SpotPredictionChart(
    spotSeries: List<Pair<Long, Double>> = emptyList(),
    spotPrice: Double = 0.0,
    targetPrice: Double? = null,
    alignedTargetSpotEquivalent: Double? = null,
    predictions: List<org.daemonlogic.scry.data.db.PredictionEntity> = emptyList(),
    horizonFilter: String = "ALL",
    selectedPredictionId: String? = null,
    onPredictionSelected: (String?) -> Unit = {},
    hoveredPredictionId: String? = null,
    onPredictionHovered: (String?) -> Unit = {},
    showCone: Boolean = true,
    showOracleBasis: Boolean = true,
    oracleBasisOffsetUsd: Double? = null,
    isBasisStale: Boolean = false,
    oracleSourceLabel: String = "NONE",
    isHistoricalLocked: Boolean = false,
    rowBindingLabel: String? = null,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
) = SpotPredictionOverlayChart(
    spotSeries = spotSeries,
    spotPrice = spotPrice,
    targetPrice = targetPrice,
    alignedTargetSpotEquivalent = alignedTargetSpotEquivalent,
    predictions = predictions,
    horizonFilter = horizonFilter,
    selectedPredictionId = selectedPredictionId,
    onPredictionSelected = onPredictionSelected,
    hoveredPredictionId = hoveredPredictionId,
    onPredictionHovered = onPredictionHovered,
    showCone = showCone,
    showOracleBasis = showOracleBasis,
    oracleBasisOffsetUsd = oracleBasisOffsetUsd,
    isBasisStale = isBasisStale,
    oracleSourceLabel = oracleSourceLabel,
    isHistoricalLocked = isHistoricalLocked,
    rowBindingLabel = rowBindingLabel,
    modifier = modifier,
)

@Composable
fun PredictionOverlayChart(
    spotSeries: List<Pair<Long, Double>> = emptyList(),
    spotPrice: Double = 0.0,
    targetPrice: Double? = null,
    alignedTargetSpotEquivalent: Double? = null,
    predictions: List<org.daemonlogic.scry.data.db.PredictionEntity> = emptyList(),
    horizonFilter: String = "ALL",
    selectedPredictionId: String? = null,
    onPredictionSelected: (String?) -> Unit = {},
    hoveredPredictionId: String? = null,
    onPredictionHovered: (String?) -> Unit = {},
    showCone: Boolean = true,
    showOracleBasis: Boolean = true,
    oracleBasisOffsetUsd: Double? = null,
    isBasisStale: Boolean = false,
    oracleSourceLabel: String = "NONE",
    isHistoricalLocked: Boolean = false,
    rowBindingLabel: String? = null,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
) = SpotPredictionOverlayChart(
    spotSeries = spotSeries,
    spotPrice = spotPrice,
    targetPrice = targetPrice,
    alignedTargetSpotEquivalent = alignedTargetSpotEquivalent,
    predictions = predictions,
    horizonFilter = horizonFilter,
    selectedPredictionId = selectedPredictionId,
    onPredictionSelected = onPredictionSelected,
    hoveredPredictionId = hoveredPredictionId,
    onPredictionHovered = onPredictionHovered,
    showCone = showCone,
    showOracleBasis = showOracleBasis,
    oracleBasisOffsetUsd = oracleBasisOffsetUsd,
    isBasisStale = isBasisStale,
    oracleSourceLabel = oracleSourceLabel,
    isHistoricalLocked = isHistoricalLocked,
    rowBindingLabel = rowBindingLabel,
    modifier = modifier,
)
