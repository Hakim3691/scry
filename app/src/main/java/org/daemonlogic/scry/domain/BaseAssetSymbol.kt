package org.daemonlogic.scry.domain

/** Shared helper that strips common stablecoin quote suffixes. */
object BaseAssetSymbol {
    fun baseAssetSymbol(raw: String): String = baseAssetSymbolOf(raw)

    fun normalize(raw: String): String = baseAssetSymbolOf(raw)
}

/** Top-level helper stripping USDT, USDC, BUSD and FDUSD. */
fun baseAssetSymbol(raw: String): String = baseAssetSymbolOf(raw)

private fun baseAssetSymbolOf(raw: String): String {
    val cleaned = raw.trim().uppercase()
    for (suffix in listOf("FDUSD", "USDC", "BUSD", "USDT")) {
        if (cleaned.length > suffix.length && cleaned.endsWith(suffix)) {
            return cleaned.dropLast(suffix.length)
        }
    }
    return cleaned
}
