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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandNeural
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary

/**
 * Unified Spot + Prediction overlay chart.
 *
 * Draws the raw Binance Spot series as a line, a dotted horizontal Target /
 * price-to-beat line, expiry markers and duration spans for predictions, compact
 * direction pins, an optional translucent cone band, and an optional oracle basis
 * reference line. Right-edge pill badges show Spot/Final and Target.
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
            val times = mutableListOf<Long>()
            val prices = mutableListOf<Double>()
            spotSeries.forEach { (t, p) ->
                if (p > 0.0) {
                    times.add(t)
                    prices.add(p)
                }
            }
            filteredPredictions.forEach { row ->
                times.add(row.issuedTimestamp)
                times.add(row.targetTimestamp)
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
        // Legend / badges row
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Spot ${if (spotPrice > 0.0) String.format(java.util.Locale.US, "%.5f", spotPrice) else "--"}",
                color = TextSecondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Target ${targetPrice?.let { String.format(java.util.Locale.US, "%.5f", it) } ?: "--"}",
                color = BrandAmber,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(modifier = Modifier.weight(1f))
            // Oracle basis badge
            if (showOracleBasis) {
                val basisText =
                    if (oracleBasisOffsetUsd == null) {
                        "Basis: Unavailable (Spot-only)"
                    } else if (isBasisStale) {
                        "Basis: stale"
                    } else {
                        "Basis: ${String.format(java.util.Locale.US, "%.5f", oracleBasisOffsetUsd)}"
                    }
                Text(
                    text = basisText,
                    color = if (oracleBasisOffsetUsd == null) BrandAmber else TextTertiary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(BrandSurface, RoundedCornerShape(8.dp))
                    .border(1.dp, BrandBorder, RoundedCornerShape(8.dp)),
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
                        val gridColor = Color(0x22FFFFFF)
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
                                        color = BrandAccent.copy(alpha = 0.08f),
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
                        label = "Spot/Final",
                        value = if (spotPrice > 0.0) Formatters.formatPriceDynamic(spotPrice) else "N/A",
                        color = BrandAccent,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    PillBadge(
                        label = if (alignedTargetSpotEquivalent != null) "Target (Spot-Eq.)" else "Target (Raw)",
                        value =
                            (alignedTargetSpotEquivalent ?: targetPrice)?.let { Formatters.formatPriceDynamic(it) } ?: "N/A",
                        color = BrandAmber,
                    )
                }
            } // Row
        } // Box outer

        // Off-screen expiry indicators (clamped +expiry).
        // Drawn as small text via Compose overlay list.

        // Directional callout chips (compact), hidden when ALL is active (tap-to-inspect).
        if (horizonFilter != "ALL" && filteredPredictions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp),
                contentPadding =
                    androidx.compose.foundation.layout
                        .PaddingValues(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(filteredPredictions.take(6).size) { index ->
                    val row = filteredPredictions.take(6)[index]
                    val emphasized = row.gateReason.equals("TRADE", ignoreCase = true)
                    val muted = row.gateReason.equals("WIDE CONE", ignoreCase = true) || row.gateReason.equals("NO TRADE", ignoreCase = true)
                    val settlementLabel = if (row.settled) "Settled" else "Pending Settlement"
                    Box(
                        modifier =
                            Modifier
                                .background(
                                    if (emphasized) BrandAccent.copy(alpha = 0.18f) else BrandCard,
                                    RoundedCornerShape(4.dp),
                                ).padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${row.horizonId} ${if (row.pUp >= row.pDown) "UP" else "DOWN"} edge ${String.format(java.util.Locale.US, "%.3f", row.netEdge)} ${row.gateReason.ifBlank { "--" }} $settlementLabel",
                            color =
                                if (emphasized) {
                                    BrandAccent
                                } else if (muted) {
                                    TextTertiary.copy(alpha = 0.5f)
                                } else {
                                    TextTertiary
                                },
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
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
                .background(color.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text = label, color = color, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        Text(text = value, color = TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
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
    modifier = modifier,
)
