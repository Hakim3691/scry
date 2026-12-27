package org.daemonlogic.scry.ui.model

import org.daemonlogic.scry.core.Formatters

/**
 * The single presentation projection for the Scry screens.
 *
 * Each screen declares the sections it may render. The screens gate their cards on
 * these counts, so a duplicate card cannot be mounted twice by accident: the
 * crosshair readout and the PRICE PREDICTION card appear exactly once on the active
 * screen, and the start screen has exactly one asset selector.
 */
data class ScryUiState(
    val sections: List<ScrySection>,
) {
    /** How many crosshair readout cards the active screen may render. */
    val crosshairCardCount: Int get() = sections.count { it == ScrySection.CROSSHAIR_READOUT }

    /** How many PRICE PREDICTION cards the active screen may render. */
    val predictionCardCount: Int get() = sections.count { it == ScrySection.PRICE_PREDICTION }

    /** How many asset selectors the start screen may render. */
    val startSelectorCount: Int get() = sections.count { it == ScrySection.ASSET_SELECTOR }

    /** True when the active forecast screen has no duplicate cards. */
    val isActiveScreenSingleCard: Boolean
        get() = crosshairCardCount == 1 && predictionCardCount == 1

    /** True when the start screen has no duplicate selector. */
    val isStartScreenSingleSelector: Boolean get() = startSelectorCount == 1

    companion object {
        /** Active forecast screen: one readout card, one prediction card. */
        val ACTIVE_SCREEN = ScryUiState(listOf(ScrySection.CROSSHAIR_READOUT, ScrySection.PRICE_PREDICTION))

        /** Start screen: one asset selector. */
        val START_SCREEN = ScryUiState(listOf(ScrySection.ASSET_SELECTOR))
    }
}

/** The cards the Scry presentation layer can render. */
enum class ScrySection {
    ASSET_SELECTOR,
    CROSSHAIR_READOUT,
    PRICE_PREDICTION,
}

/**
 * Quick-pick chip prices come from the Spot universe snapshot only while it is fresh.
 *
 * A cached or missing price would show a number that no longer matches the market,
 * which is exactly the stale `BTC $49,196.50000` the start screen used to show. When
 * the snapshot is older than [PRICE_TTL_MS] the chip shows [PLACEHOLDER] instead.
 */
object ScryQuickPick {
    /** How long a Spot universe snapshot counts as fresh. */
    const val PRICE_TTL_MS: Long = 120_000L

    /** Shown when no fresh price exists. */
    const val PLACEHOLDER: String = "\u2014"

    /** True when [updatedAtMs] is recent enough for [nowMs]. */
    fun isFresh(
        updatedAtMs: Long,
        nowMs: Long,
    ): Boolean = updatedAtMs > 0L && (nowMs - updatedAtMs) in 0..PRICE_TTL_MS

    /** Chip price text: the Spot price while fresh, otherwise the placeholder. */
    fun priceText(
        lastPrice: Double,
        updatedAtMs: Long,
        nowMs: Long,
    ): String =
        if (lastPrice > 0.0 && isFresh(updatedAtMs, nowMs)) {
            Formatters.formatPrice5Dec(lastPrice)
        } else {
            PLACEHOLDER
        }
}
