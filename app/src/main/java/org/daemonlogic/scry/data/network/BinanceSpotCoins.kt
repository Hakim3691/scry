package org.daemonlogic.scry.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Loads the full set of non-dead (TRADING) Binance spot coins.
 *
 * "Non-dead" means the symbol's venue status is `TRADING` (not `BREAK`,
 * `HALT` or any delisted state). Only USDT pairs are kept, matching the
 * app's selection/evaluation domain.
 */
object BinanceSpotCoins {
    const val QUOTE_SUFFIX = "USDT"
    const val STATUS_TRADING = "TRADING"

    private val spotEndpoints =
        listOf(
            "https://data-api.binance.vision",
            "https://api.binance.com",
            "https://api1.binance.com",
            "https://api2.binance.com",
            "https://api3.binance.com",
        )

    const val ENDPOINT_PATH = "/api/v3/exchangeInfo"

    private val client =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

    /**
     * Pure parser: turns a Binance `/api/v3/exchangeInfo` response into the
     * sorted list of non-dead spot coin symbols. Exposed for unit testing.
     */
    fun parseSymbols(json: String): List<String> = parseNonDeadSpotCoins(json)

    fun parseNonDeadSpotCoins(json: String): List<String> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val symbols = root.optJSONArray("symbols") ?: return emptyList()
        val result = LinkedHashSet<String>()
        for (i in 0 until symbols.length()) {
            val row = symbols.optJSONObject(i) ?: continue
            val symbol = row.optString("symbol").trim()
            if (symbol.isBlank()) continue
            if (!symbol.endsWith(QUOTE_SUFFIX)) continue
            val status = row.optString("status")
            if (status != STATUS_TRADING) continue
            // Spot trading must be allowed; missing flag defaults to allowed.
            if (!row.optBoolean("isSpotTradingAllowed", true)) continue
            result.add(symbol)
        }
        return result.sorted()
    }

    /** Alias kept for callers that expect a "fetch" verb. */
    fun parse(json: String): List<String> = parseSymbols(json)

    /**
     * Fetches the non-dead spot coin list from Binance, trying the public
     * spot mirrors in order. Returns an empty list on failure.
     */
    suspend fun fetch(): List<String> = fetchSymbols()

    suspend fun fetchSymbols(): List<String> = fetchNonDeadSpotCoins()

    suspend fun fetchNonDeadSpotCoins(): List<String> =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null
            for (base in spotEndpoints) {
                val url = base + ENDPOINT_PATH
                try {
                    val request =
                        Request.Builder()
                            .url(url)
                            .header("User-Agent", "Scry/1.0")
                            .header("Accept", "application/json")
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = IOException("HTTP ${response.code} from $url")
                            return@use
                        }
                        val body = response.body?.string()?.trim()
                        if (body.isNullOrBlank() || body.startsWith("<")) {
                            lastError = IOException("Non-JSON response from $url")
                            return@use
                        }
                        val parsed = parseSymbols(body)
                        if (parsed.isNotEmpty()) return@withContext parsed
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            emptyList()
        }

    /** Convenience aliases. */
    suspend fun load(): List<String> = fetch()
    suspend fun loadActiveCoins(): List<String> = fetch()
}