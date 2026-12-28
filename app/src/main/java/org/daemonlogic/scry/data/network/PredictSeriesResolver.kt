package org.daemonlogic.scry.data.network

/**
 * Result of resolving a Scry (asset, horizon) pair to a Predict.fun series slug.
 *
 * Only [Matched] may drive a `/v1/series/{slug}/rounds` call. The other two cases
 * short-circuit before any URL is built, so unsupported assets/horizons never
 * reach Predict.fun and are not counted as HTTP errors.
 */
sealed interface SeriesLookupResult {
    data class Matched(
        val slug: String,
        val intervalSeconds: Int,
    ) : SeriesLookupResult

    data class UnsupportedAsset(
        val asset: String,
    ) : SeriesLookupResult

    data class UnsupportedHorizon(
        val asset: String,
        val horizonSeconds: Int,
    ) : SeriesLookupResult
}

/**
 * One Predict.fun series as exposed by `GET /v1/series`.
 */
data class SeriesDescriptor(
    val slug: String,
    val symbol: String, // normalized, e.g. "BNB"
    val intervalSeconds: Int, // e.g. 300 for 5m, 900 for 15m
    val isActive: Boolean = true,
)

/**
 * Strict resolver: an (asset, horizon) pair resolves only when an active series
 * for that asset advertises the exact horizon length.
 */
class PredictSeriesResolver(
    private val seriesCatalog: List<SeriesDescriptor>,
) {
    fun resolve(
        asset: String,
        horizonSeconds: Int,
    ): SeriesLookupResult {
        val normalizedAsset = asset.trim().uppercase()
        val byAsset =
            seriesCatalog.filter { it.symbol.equals(normalizedAsset, ignoreCase = true) }
        if (byAsset.isEmpty()) {
            return SeriesLookupResult.UnsupportedAsset(normalizedAsset)
        }
        val match =
            byAsset.firstOrNull { it.isActive && it.intervalSeconds == horizonSeconds }
                ?: byAsset.firstOrNull { it.intervalSeconds == horizonSeconds }
                ?: return SeriesLookupResult.UnsupportedHorizon(normalizedAsset, horizonSeconds)
        return SeriesLookupResult.Matched(slug = match.slug, intervalSeconds = match.intervalSeconds)
    }
}

/**
 * Adapter from Scry horizon labels/enums to whole seconds, so callers can pass
 * either a `kotlin.time.Duration`-derived value or a horizon string.
 */
object HorizonDurationAdapter {
    fun toSeconds(horizon: String): Int {
        val trimmed = horizon.trim().lowercase()
        trimmed.toIntOrNull()?.let { return it }
        trimmed.removeSuffix("s").toIntOrNull()?.let { return it }
        val match = Regex("^(\\d+)\\s*(m|min|h|d)$").find(trimmed)
        if (match != null) {
            val value = match.groupValues[1].toIntOrNull() ?: 0
            return when (match.groupValues[2]) {
                "m", "min" -> value * 60
                "h" -> value * 3600
                "d" -> value * 86400
                else -> value
            }
        }
        return when (trimmed) {
            "1m" -> 60
            "5m" -> 300
            "15m" -> 900
            "30m" -> 1800
            "1h" -> 3600
            else -> 0
        }
    }

    fun toSeconds(duration: kotlin.time.Duration): Int = duration.inWholeSeconds.toInt()
}
