package org.daemonlogic.scry.ui.components

import java.util.Locale

/** Shared formatter for market odds so both surfaces use identical 2-decimal output. */
object MarketOddsFormatter {
    fun format(value: Double?): String =
        value?.let { String.format(Locale.US, "%.2f", it) } ?: "--"

    fun formatPercent(value: Double?): String =
        value?.let { String.format(Locale.US, "%.2f%%", it) } ?: "--"
}

/** Functional alias for callers that prefer a free function. */
fun formatMarketOdds(value: Double?): String = MarketOddsFormatter.format(value)

/** Functional alias for percent output. */
fun formatMarketOddsPercent(value: Double?): String = MarketOddsFormatter.formatPercent(value)