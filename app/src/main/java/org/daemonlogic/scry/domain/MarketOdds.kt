package org.daemonlogic.scry.domain

/** A usable market odds value is a finite probability strictly inside (0, 1). */
fun Double?.validMarketOddsOrNull(): Double? = this?.takeIf { it.isFinite() && it > 0.0 && it < 1.0 }

/**
 * Resolves an Up / Down quote pair from observed values only.
 *
 * A missing side is derived from the other side. When neither side was observed the
 * result is `null / null`; this function never invents a 0.52 / 0.48 baseline.
 */
fun resolveObservedMarketOdds(
    up: Double?,
    down: Double?,
): Pair<Double?, Double?> {
    val validUp = up.validMarketOddsOrNull()
    val validDown = down.validMarketOddsOrNull() ?: validUp?.let { 1.0 - it }
    val resolvedUp = validUp ?: validDown?.let { 1.0 - it }
    val resolvedDown = validDown ?: resolvedUp?.let { 1.0 - it }
    return resolvedUp to resolvedDown
}

/**
 * Net edge is displayable only when a complete Up/Down quote pair is bound.
 *
 * An unbound, partial, or expired quote means no market edge exists, so the UI shows
 * `--` instead of a positive value from the modelled baseline. This never invents an
 * odds value.
 */
fun resolveDisplayNetEdge(
    netEdge: Double?,
    upProb: Double?,
    downProb: Double?,
): Double? {
    if (upProb.validMarketOddsOrNull() == null || downProb.validMarketOddsOrNull() == null) return null
    return netEdge?.takeIf { it.isFinite() }
}
