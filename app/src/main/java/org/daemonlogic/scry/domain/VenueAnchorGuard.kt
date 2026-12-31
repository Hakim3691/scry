package org.daemonlogic.scry.domain

/**
 * Guard for Predict.fun venue price-to-beat anchors.
 */
object VenueAnchorGuard {
    /** Maximum allowed relative divergence between the venue anchor and the round anchor. */
    const val DIVERGENCE_THRESHOLD = 0.02

    /** Relative divergence of [venuePriceToBeat] from [anchorPrice]. Returns 0 when inputs are invalid. */
    fun divergencePercent(
        venuePriceToBeat: Double?,
        anchorPrice: Double,
    ): Double {
        if (venuePriceToBeat == null || !venuePriceToBeat.isFinite() || venuePriceToBeat <= 0.0) return 0.0
        if (!anchorPrice.isFinite() || anchorPrice <= 0.0) return 0.0
        return kotlin.math.abs(venuePriceToBeat - anchorPrice) / anchorPrice
    }

    /** True when the venue anchor diverges beyond the threshold from the round anchor. */
    fun isDivergent(
        venuePriceToBeat: Double?,
        anchorPrice: Double,
    ): Boolean = divergencePercent(venuePriceToBeat, anchorPrice) > DIVERGENCE_THRESHOLD

    /**
     * Warning-only: returns [venuePriceToBeat] unchanged. Divergence is reported via
     * [isDivergent] / [divergencePercent] and logged by callers; nothing is quarantined.
     */
    fun quarantine(
        venuePriceToBeat: Double?,
        anchorPrice: Double,
    ): Double? = venuePriceToBeat
}
