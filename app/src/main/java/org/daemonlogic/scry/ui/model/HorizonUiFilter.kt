package org.daemonlogic.scry.ui.model

/**
 * Horizon values shown by the PRICE PREDICTION UI.
 *
 * Filtering is UI-only: 1m and 30m records, engine evaluation, and settlement stay
 * intact. The screen and view-model use these helpers so the visible row list, the
 * Pend/Settled counters, and the Cone summary always agree.
 */
val UI_HORIZON_CHIPS: List<String> = listOf("ALL", "5m", "15m", "1h")

/** Horizons kept out of the UI chip strip and the ALL view (data is not deleted). */
val UI_HIDDEN_HORIZONS: Set<String> = setOf("1m", "30m")

/** Converts a persisted or stale filter value to a visible UI filter. */
fun normalizeUiHorizonFilter(filter: String): String {
    val trimmed = filter.trim()
    return if (trimmed == "ALL" || trimmed in UI_HORIZON_CHIPS) trimmed else "ALL"
}

/** True when a row is visible under [filter] in the UI-only horizon view. */
fun isHorizonVisibleInUi(
    horizonId: String,
    filter: String,
): Boolean {
    if (horizonId in UI_HIDDEN_HORIZONS) return false
    val effective = normalizeUiHorizonFilter(filter)
    return effective == "ALL" || horizonId == effective
}
