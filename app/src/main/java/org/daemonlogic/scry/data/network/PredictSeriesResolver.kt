package org.daemonlogic.scry.data.network

fun normalizeBaseAsset(raw: String): String {
    val cleaned = raw.trim().uppercase().filter { it.isLetterOrDigit() }
    return when {
        cleaned.length > 4 && cleaned.endsWith("USDT") -> cleaned.dropLast(4)
        cleaned.length > 3 && cleaned.endsWith("USD") -> cleaned.dropLast(3)
        else -> cleaned
    }
}

fun baseAssetSymbol(raw: String): String =
    org.daemonlogic.scry.domain
        .baseAssetSymbol(raw)

object BaseAssetNormalizer {
    fun normalize(raw: String): String = normalizeBaseAsset(raw)
}

sealed interface SeriesLookupResult {
    data class Matched(
        val slug: String,
        val intervalSeconds: Int,
    ) : SeriesLookupResult

    data class Resolved(
        val slug: String,
        val intervalSeconds: Int,
        val round: RoundMatch? = null,
    ) : SeriesLookupResult

    data class UnsupportedAsset(
        val asset: String,
    ) : SeriesLookupResult

    data class UnsupportedHorizon(
        val asset: String,
        val horizonSeconds: Int,
    ) : SeriesLookupResult

    data class NoActiveRound(
        val asset: String,
        val horizonSeconds: Int,
        val reason: String? = null,
    ) : SeriesLookupResult

    data class MissingApiKey(
        val message: String? = null,
    ) : SeriesLookupResult

    data class AuthError(
        val statusCode: Int? = null,
        val body: String? = null,
        val apiCode: String? = null,
    ) : SeriesLookupResult

    data class FetchError(
        val statusCode: Int? = null,
        val body: String? = null,
        val apiCode: String? = null,
        val cause: Throwable? = null,
    ) : SeriesLookupResult

    data class InvalidParams(
        val message: String? = null,
    ) : SeriesLookupResult
}

typealias RoundLookupResult = SeriesLookupResult
typealias RoundResolutionResult = SeriesLookupResult
typealias PredictLookupResult = SeriesLookupResult

data class SeriesDescriptor(
    val slug: String,
    val symbol: String,
    val intervalSeconds: Int,
    val isActive: Boolean = true,
    val marketVariant: String? = null,
)

class PredictSeriesResolver(
    private val seriesCatalog: List<SeriesDescriptor>,
) {
    fun resolve(
        asset: String,
        horizonSeconds: Int,
    ): SeriesLookupResult {
        val normalizedAsset = normalizeBaseAsset(asset)
        val byAsset = seriesCatalog.filter { normalizeBaseAsset(it.symbol) == normalizedAsset }
        if (byAsset.isEmpty()) return SeriesLookupResult.UnsupportedAsset(normalizedAsset)
        val active = byAsset.filter { it.isActive }
        if (active.isEmpty()) return SeriesLookupResult.NoActiveRound(normalizedAsset, horizonSeconds, "inactive series")
        val exact = active.filter { it.intervalSeconds == horizonSeconds }
        if (exact.isEmpty()) return SeriesLookupResult.UnsupportedHorizon(normalizedAsset, horizonSeconds)
        val match = exact.maxByOrNull { variantRank(it) } ?: exact.first()
        return SeriesLookupResult.Matched(match.slug, match.intervalSeconds)
    }

    companion object {
        fun normalizeBaseAsset(raw: String): String =
            org.daemonlogic.scry.data.network
                .normalizeBaseAsset(raw)

        fun baseSymbol(raw: String): String = normalizeBaseAsset(raw)

        fun baseAssetSymbol(raw: String): String =
            org.daemonlogic.scry.domain
                .baseAssetSymbol(raw)
    }

    private fun variantRank(descriptor: SeriesDescriptor): Int =
        when (descriptor.marketVariant?.uppercase()) {
            "CRYPTO_UP_DOWN" -> 2
            else -> if (descriptor.slug.contains("updown", ignoreCase = true)) 1 else 0
        }
}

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
