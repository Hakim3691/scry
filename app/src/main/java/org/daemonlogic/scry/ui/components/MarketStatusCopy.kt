package org.daemonlogic.scry.ui.components

/** Short user-facing labels for internal Predict.fun market status values. */
internal fun marketStatusLabel(status: String?): String {
    val raw = status?.trim().orEmpty()
    if (raw.isBlank()) return "--"
    return when {
        raw.equals("LIVE", ignoreCase = true) -> "LIVE"
        raw.equals("FETCH_ERROR", ignoreCase = true) -> "Connection issue"
        raw.equals("AUTH_ERROR", ignoreCase = true) -> "Key rejected"
        raw.equals("MISSING_API_KEY", ignoreCase = true) -> "Not configured"
        raw.equals("INVALID_PARAMS", ignoreCase = true) -> "Unavailable"
        raw.equals("Stale", ignoreCase = true) -> "Quote delayed"
        raw.equals("PARTIAL_QUOTE", ignoreCase = true) -> "Quote unavailable"
        raw.startsWith("Connecting", ignoreCase = true) -> "Connecting"
        raw.contains("unsupported horizon", ignoreCase = true) ||
            raw.contains("unsupported timeframe", ignoreCase = true) -> "Not on this timeframe"
        raw.contains("unsupported asset", ignoreCase = true) -> "Not on this coin"
        raw.contains("no active round", ignoreCase = true) -> "No open round"
        raw.contains("round not found", ignoreCase = true) -> "No matching round"
        raw.startsWith("Predict.fun", ignoreCase = true) -> "Unavailable"
        else -> "Unavailable"
    }
}

/** Optional detail line for a degraded market status. */
internal fun marketStatusDetail(status: String?): String {
    val raw = status?.trim().orEmpty()
    return when {
        raw.isBlank() -> "No market connection yet."
        raw.equals("FETCH_ERROR", ignoreCase = true) -> "Could not reach the market. Try again shortly."
        raw.equals("AUTH_ERROR", ignoreCase = true) -> "The market rejected the API key."
        raw.equals("MISSING_API_KEY", ignoreCase = true) -> "Add a Predict.fun API key to load live odds."
        raw.equals("INVALID_PARAMS", ignoreCase = true) -> "This market round could not be loaded."
        raw.equals("Stale", ignoreCase = true) -> "The live quote stopped updating."
        raw.equals("PARTIAL_QUOTE", ignoreCase = true) -> "Both sides of the market quote are required."
        raw.startsWith("Connecting", ignoreCase = true) -> "Connecting to the market."
        raw.contains("unsupported horizon", ignoreCase = true) ||
            raw.contains("unsupported timeframe", ignoreCase = true) -> "This market does not offer this timeframe."
        raw.contains("unsupported asset", ignoreCase = true) -> "This market does not list this coin."
        raw.contains("no active round", ignoreCase = true) -> "There is no open market round for this time."
        raw.contains("round not found", ignoreCase = true) -> "No market round matched this forecast."
        else -> "Market odds are unavailable right now."
    }
}

/** Short user-facing trade gate text. Internal gate codes stay unchanged. */
internal fun friendlyGateReason(reason: String?): String =
    when (reason?.trim()?.uppercase().orEmpty()) {
        "", "OK", "TRADE" -> "Ready"
        "NO TRADE" -> "No trade signal"
        "WIDE CONE" -> "Range too wide"
        "NO ORACLE PROXY" -> "Oracle source unavailable"
        "STALE BASIS" -> "Basis delayed"
        "BASIS RISK" -> "High basis risk"
        else -> "No trade signal"
    }

/** Friendly no-trade banner for the basis guardrail. */
internal fun basisRiskIndicatorCopy(guardrailReason: String?): String =
    when (guardrailReason?.trim()?.uppercase()) {
        "NO ORACLE PROXY" -> BASIS_UNAVAILABLE_NO_TRADE
        "STALE BASIS" -> BASIS_DELAYED_NO_TRADE
        else -> HIGH_BASIS_RISK_NO_TRADE
    }

internal const val HIGH_BASIS_RISK_NO_TRADE = "High basis risk \u2014 no trade"
internal const val BASIS_UNAVAILABLE_NO_TRADE = "Basis unavailable \u2014 no trade"
internal const val BASIS_DELAYED_NO_TRADE = "Basis delayed \u2014 no trade"
