package org.daemonlogic.scry.domain.screener

import org.daemonlogic.scry.data.model.FilterBadgeData
import org.daemonlogic.scry.data.model.ScreenedCoin

/**
 * Fallback active-coin rows shown before the venue universe loads, or when the
 * device has no usable network on first launch.
 *
 * The start screen must always render the searchable coin combo (Scry PRD
 * Feature 2), so the selector falls back to these pinned reference prices
 * instead of an empty dropdown. Live ticker rows replace them as soon as the
 * venue answers. Selecting a reference coin still triggers the normal
 * evaluation path; no price is ever shown as a forecast from this list.
 */
object ReferenceCoins {
    private fun reference(
        symbol: String,
        price: Double,
    ): ScreenedCoin =
        ScreenedCoin(
            symbol = symbol,
            lastPrice = price,
            highPrice = price,
            lowPrice = price,
            openPrice = price,
            volume = 0.0,
            realTakerBuyRatio = 0.0,
            displacement = 0.0,
            exactOI = 0.0,
            volToOiRatio = 0.0,
            priceChangePercent = 0.0,
            calmarRatio = 1.0,
            sharpeRatio = 1.0,
            annualizedVol = 0.0,
            maxDrawdown = 0.0,
            daysPassedAll = 0,
            passedTodayAll = false,
            passed10DRule = false,
            filter1 = FilterBadgeData(false, ""),
            filter2 = FilterBadgeData(false, ""),
            filter3 = FilterBadgeData(false, ""),
            filter4 = FilterBadgeData(false, ""),
        )

    val ALL: List<ScreenedCoin> =
        listOf(
            reference("VVVUSDT", 33.64900),
            reference("BTCUSDT", 87250.00000),
            reference("ETHUSDT", 2950.50000),
            reference("SOLUSDT", 142.35000),
            reference("BNBUSDT", 615.20000),
            reference("XRPUSDT", 2.24500),
            reference("DOGEUSDT", 0.31450),
            reference("ADAUSDT", 0.91200),
            reference("AVAXUSDT", 28.40000),
            reference("LINKUSDT", 18.75000),
            reference("SUIUSDT", 3.84200),
            reference("LTCUSDT", 104.60000),
            reference("DOTUSDT", 6.21500),
            reference("NEARUSDT", 5.48000),
            reference("APTUSDT", 8.92000),
            reference("ARBUSDT", 0.68500),
            reference("OPUSDT", 1.84500),
            reference("INJUSDT", 23.10000),
            reference("TIAUSDT", 4.62000),
            reference("SEIUSDT", 0.45200),
        )

    fun find(symbol: String): ScreenedCoin? = ALL.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }

    /** Base asset label: `VVVUSDT` -> `VVV`. */
    fun baseSymbol(symbol: String): String =
        org.daemonlogic.scry.domain
            .baseAssetSymbol(symbol)

    /** Shared base-asset helper stripping USDT, USDC, BUSD and FDUSD. */
    fun baseAssetSymbol(symbol: String): String =
        org.daemonlogic.scry.domain
            .baseAssetSymbol(symbol)

    /** Rows matching the dropdown's type-to-filter query. */
    fun filter(query: String): List<ScreenedCoin> {
        val term = query.trim()
        if (term.isEmpty()) return ALL
        return ALL.filter { coin ->
            val base = baseSymbol(coin.symbol)
            base.contains(term, ignoreCase = true) || coin.symbol.contains(term, ignoreCase = true)
        }
    }
}
