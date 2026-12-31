package org.daemonlogic.scry.domain

import org.daemonlogic.scry.data.db.PredictionEntity

/**
 * Canonical settlement anchor for one evaluation mode.
 *
 * `VENUE` is used for Predict.fun-backed rounds: the outcome compares the venue final
 * price with the venue price to beat. `BINANCE_FALLBACK` is used only when the row has
 * no venue price to beat: the outcome compares Binance spot with the Binance round-open
 * base price. Cone coverage, deviation (`errorPct`), directional rate, Brier and log
 * loss all resolve their outcome through this one anchor.
 */
enum class SettlementAnchorMode {
    VENUE,
    BINANCE_FALLBACK,
}

data class SettlementAnchor(
    val mode: SettlementAnchorMode,
    val priceToBeat: Double,
    val priceToBeatSource: String,
    val finalPriceSource: String,
    val detail: String,
) {
    /** Up when the realized final price is at or above the active anchor. */
    fun isUp(realizedFinalPrice: Double): Boolean = realizedFinalPrice >= priceToBeat
}

fun resolveSettlementAnchor(row: PredictionEntity): SettlementAnchor =
    resolveSettlementAnchor(
        venuePriceToBeat = row.venuePriceToBeat,
        basePrice = row.basePrice,
        realizedPrice = row.realizedPrice,
    )

fun resolveSettlementAnchor(
    venuePriceToBeat: Double?,
    basePrice: Double,
    realizedPrice: Double? = null,
): SettlementAnchor {
    val venue = venuePriceToBeat?.takeIf { it.isFinite() && it > 0.0 }
    val finalText = realizedPrice?.takeIf { it.isFinite() && it > 0.0 }?.let { String.format(java.util.Locale.US, "$%.2f", it) }
    return if (venue != null) {
        SettlementAnchor(
            mode = SettlementAnchorMode.VENUE,
            priceToBeat = venue,
            priceToBeatSource = "venue price-to-beat",
            finalPriceSource = "venue final price",
            detail =
                "Anchor: venue price-to-beat ${fmt(venue)} vs venue final price ${finalText ?: "--"}",
        )
    } else {
        SettlementAnchor(
            mode = SettlementAnchorMode.BINANCE_FALLBACK,
            priceToBeat = basePrice,
            priceToBeatSource = "Binance round-open base price",
            finalPriceSource = "Binance spot",
            detail =
                "Anchor: Binance round-open base price ${fmt(basePrice)} vs Binance spot ${finalText ?: "--"}",
        )
    }
}

private fun fmt(value: Double): String =
    if (value.isFinite()) String.format(java.util.Locale.US, "$%.2f", value) else "--"
