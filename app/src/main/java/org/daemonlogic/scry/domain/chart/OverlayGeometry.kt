package org.daemonlogic.scry.domain.chart

/**
 * Pure geometry helpers for the unified Spot + Prediction overlay chart.
 *
 * These helpers map timestamps/prices to canvas coordinates and handle the
 * edge cases (stale ticks, off-screen expiries, empty horizons) without any
 * Android/Compose dependency, so they can be unit-tested directly.
 *
 * Sign convention and alignment formulas are reused from the alignment layer;
 * this module only deals with pixel mapping.
 */
data class ChartBounds(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float,
    val bottom: Float,
    val minTimeMs: Long,
    val maxTimeMs: Long,
    val minPrice: Double,
    val maxPrice: Double,
)

data class ChartPoint(
    val timeMs: Long,
    val price: Double,
)

data class OverlayMarker(
    val id: String,
    val timeMs: Long,
    val price: Double,
    val x: Float,
    val y: Float,
    val clampedToRightEdge: Boolean = false,
    val label: String? = null,
)

data class PredictionOverlay(
    val predictionId: String,
    val symbol: String,
    val horizonId: String,
    val createdAtMs: Long,
    val expiryMs: Long,
    val predictedPrice: Double,
    val pUp: Double,
    val pDown: Double,
    val netEdge: Double,
    val gateReason: String,
    val settled: Boolean,
    val inCone: Boolean?,
    val targetPrice: Double?,
    val startX: Float,
    val endX: Float,
    val predictedY: Float,
    val expiryClamped: Boolean,
    val expiryIndicator: String?,
)

object OverlayGeometry {
    /** Map a timestamp to an x coordinate inside [bounds]. */
    fun timeToX(
        timeMs: Long,
        bounds: ChartBounds,
    ): Float {
        val span = (bounds.maxTimeMs - bounds.minTimeMs).coerceAtLeast(1L)
        val ratio = ((timeMs - bounds.minTimeMs).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
        return bounds.left + (ratio * (bounds.right - bounds.left).toDouble()).toFloat()
    }

    /** Map a price to a y coordinate inside [bounds] (higher price = smaller y). */
    fun priceToY(
        price: Double,
        bounds: ChartBounds,
    ): Float {
        val span = (bounds.maxPrice - bounds.minPrice).coerceAtLeast(1e-9)
        val ratio = ((price - bounds.minPrice) / span).coerceIn(0.0, 1.0)
        return bounds.bottom - (ratio * (bounds.bottom - bounds.top).toDouble()).toFloat()
    }

    /** Inverse of [timeToX]. */
    fun xToTime(
        x: Float,
        bounds: ChartBounds,
    ): Long {
        val width = (bounds.right - bounds.left).coerceAtLeast(1f)
        val ratio = ((x - bounds.left) / width).coerceIn(0f, 1f)
        val span = (bounds.maxTimeMs - bounds.minTimeMs).coerceAtLeast(1L)
        return bounds.minTimeMs + (ratio * span.toDouble()).toLong()
    }

    /** Inverse of [priceToY]. */
    fun yToPrice(
        y: Float,
        bounds: ChartBounds,
    ): Double {
        val height = (bounds.bottom - bounds.top).coerceAtLeast(1f)
        val ratio = ((bounds.bottom - y) / height).coerceIn(0f, 1f)
        val span = (bounds.maxPrice - bounds.minPrice).coerceAtLeast(1e-9)
        return bounds.minPrice + ratio * span
    }

    /**
     * Clamp an expiry timestamp to the right edge of the chart. Returns the
     * clamped x coordinate and a flag indicating whether it overflowed.
     */
    fun clampExpiryToRightEdge(
        expiryMs: Long,
        bounds: ChartBounds,
    ): Pair<Float, Boolean> {
        val span = (bounds.maxTimeMs - bounds.minTimeMs).coerceAtLeast(1L)
        val ratio = (expiryMs - bounds.minTimeMs).toDouble() / span.toDouble()
        val overflow = ratio > 1.0
        val x = if (overflow) bounds.right else timeToX(expiryMs, bounds)
        return x to overflow
    }

    /** Label shown next to a clamped expiry marker. */
    fun expiryIndicator(overflow: Boolean): String? = if (overflow) "+expiry" else null

    /** Build a [ChartBounds] from raw series, with padding. */
    fun buildBounds(
        times: List<Long>,
        prices: List<Double>,
        left: Float = 0f,
        top: Float = 0f,
        right: Float,
        bottom: Float,
        timePaddingMs: Long = 0L,
        pricePaddingRatio: Double = 0.08,
    ): ChartBounds {
        val minT = times.minOrNull() ?: 0L
        val maxT = times.maxOrNull() ?: (minT + 1L)
        val minP = prices.minOrNull() ?: 0.0
        val maxP = prices.maxOrNull() ?: (minP + 1.0)
        val spanP = (maxP - minP).coerceAtLeast(1e-9)
        return ChartBounds(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            minTimeMs = minT - timePaddingMs,
            maxTimeMs = (maxT + timePaddingMs).coerceAtLeast(minT + 1L),
            minPrice = minP - spanP * pricePaddingRatio,
            maxPrice = maxP + spanP * pricePaddingRatio,
        )
    }

    /** Map a prediction row into an overlay descriptor. */
    fun mapPrediction(
        predictionId: String,
        symbol: String,
        horizonId: String,
        createdAtMs: Long,
        expiryMs: Long,
        predictedPrice: Double,
        pUp: Double,
        pDown: Double,
        netEdge: Double,
        gateReason: String,
        settled: Boolean,
        inCone: Boolean?,
        targetPrice: Double?,
        bounds: ChartBounds,
    ): PredictionOverlay {
        val (startX, _) = clampExpiryToRightEdge(createdAtMs, bounds)
        val (endX, overflow) = clampExpiryToRightEdge(expiryMs, bounds)
        val predictedY = priceToY(predictedPrice, bounds)
        return PredictionOverlay(
            predictionId = predictionId,
            symbol = symbol,
            horizonId = horizonId,
            createdAtMs = createdAtMs,
            expiryMs = expiryMs,
            predictedPrice = predictedPrice,
            pUp = pUp,
            pDown = pDown,
            netEdge = netEdge,
            gateReason = gateReason,
            settled = settled,
            inCone = inCone,
            targetPrice = targetPrice,
            startX = startX,
            endX = endX,
            predictedY = predictedY,
            expiryClamped = overflow,
            expiryIndicator = expiryIndicator(overflow),
        )
    }

    /** Distance from spot price to target price. */
    fun distanceToTarget(
        spot: Double?,
        target: Double?,
    ): Double? {
        if (spot == null || target == null) return null
        if (spot <= 0.0) return null
        return spot - target
    }

    /** Whether a prediction is pending settlement. */
    fun isPending(settled: Boolean): Boolean = !settled

    /** Compact gate label emphasis: TRADE emphasized, others muted. */
    fun gateEmphasis(gateReason: String): Boolean = gateReason.equals("TRADE", ignoreCase = true)

    /** Whether a gate reason is muted (WIDE CONE / NO TRADE). */
    fun gateMuted(gateReason: String): Boolean = !gateEmphasis(gateReason)

    /** Whether a prediction is pending settlement (active border/pulse). */
    fun isPendingSettlement(settled: Boolean): Boolean = !settled

    /** Settlement marker label: Pending Settlement vs Settled (hit/miss). */
    fun settlementLabel(
        settled: Boolean,
        inCone: Boolean?,
    ): String =
        if (!settled) {
            "Pending Settlement"
        } else if (inCone == true) {
            "Settled (hit)"
        } else {
            "Settled (miss)"
        }

    /** Collision avoidance: de-duplicate overlapping markers when ALL horizons active. */
    fun collisionAvoidance(markerIds: List<String>): List<String> = markerIds.distinct()

    /**
     * Clamp a plotted dot/marker strictly to the active X (time) and Y (price) viewport so
     * out-of-window historical dots never stack in the bottom-left corner.
     */
    fun clampDotToViewport(
        timeMs: Long,
        price: Double,
        bounds: ChartBounds,
    ): Pair<Float, Float> {
        val clampedTime = timeMs.coerceIn(bounds.minTimeMs, bounds.maxTimeMs)
        val clampedPrice = price.coerceIn(bounds.minPrice, bounds.maxPrice)
        return timeToX(clampedTime, bounds) to priceToY(clampedPrice, bounds)
    }

    /** Whether a time/price point falls inside the active viewport. */
    fun isInViewport(
        timeMs: Long,
        price: Double,
        bounds: ChartBounds,
    ): Boolean = timeMs in bounds.minTimeMs..bounds.maxTimeMs && price in bounds.minPrice..bounds.maxPrice
}

// Aliases for callers/tests that use different names.
typealias ChartGeometry = OverlayGeometry
typealias GeometryMapper = OverlayGeometry

object OverlayGeometryMapper {
    fun timeToX(
        timeMs: Long,
        bounds: ChartBounds,
    ): Float = OverlayGeometry.timeToX(timeMs, bounds)

    fun priceToY(
        price: Double,
        bounds: ChartBounds,
    ): Float = OverlayGeometry.priceToY(price, bounds)

    fun clampExpiryToRightEdge(
        expiryMs: Long,
        bounds: ChartBounds,
    ): Pair<Float, Boolean> = OverlayGeometry.clampExpiryToRightEdge(expiryMs, bounds)

    fun buildBounds(
        times: List<Long>,
        prices: List<Double>,
        left: Float = 0f,
        top: Float = 0f,
        right: Float,
        bottom: Float,
    ): ChartBounds = OverlayGeometry.buildBounds(times, prices, left, top, right, bottom)
}
