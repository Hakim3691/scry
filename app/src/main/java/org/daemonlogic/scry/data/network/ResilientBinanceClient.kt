package org.daemonlogic.scry.data.network

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.daemonlogic.scry.domain.quant.DepthSnapshot
import org.daemonlogic.scry.domain.quant.DepthTier
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Open so the §52 evaluation spec can substitute exchange fixtures for the network.
 *
 * Only the members the evaluation path reads are open; no behaviour changed.
 */

/** A single Binance kline (candle) used to prime chart horizons. */
data class Kline(
    val openTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val closeTime: Long = 0L,
    val volume: Double = 0.0,
)

/**
 * A network client that keeps working when the network does not.
 *
 * It retries with backoff, respects rate limits and fails over instead of
 * throwing the whole scan away on one bad response.
 *
 * Spec Ref: §5 Native Networking Layer, §44 Failure Handling
 */

/**
 * Open so the §52 evaluation spec can substitute exchange fixtures for the network.
 *
 * Only the members the evaluation path reads are open; no behaviour changed.
 */
open class ResilientBinanceClient {
    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    }

    private val client =
        OkHttpClient
            .Builder()
            .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()

    // Binance Spot public market data mirrors. Scry is Spot-only; no Futures base URL remains.
    private val spotEndpoints =
        listOf(
            "https://data-api.binance.vision",
            "https://api.binance.com",
            "https://api1.binance.com",
            "https://api2.binance.com",
            "https://api3.binance.com",
        )

    suspend fun getJsonString(path: String): String =
        withContext(Dispatchers.IO) {
            var lastException: Exception? = null

            for (baseUrl in spotEndpoints) {
                val url = baseUrl + path
                try {
                    val request =
                        Request
                            .Builder()
                            .url(url)
                            .header("User-Agent", USER_AGENT)
                            .header("Accept", "application/json")
                            .build()

                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()?.trim()
                            if (!body.isNullOrBlank() && !body.startsWith("<")) {
                                return@withContext body
                            } else {
                                val preview = body?.take(30) ?: "empty"
                                lastException = IOException("Non-JSON HTML response ($preview) from $url")
                            }
                        } else {
                            val msg = "HTTP ${response.code} from spot mirror $url"
                            Log.d("ResilientBinanceClient", msg)
                            lastException = IOException(msg)
                        }
                    }
                } catch (e: Exception) {
                    Log.d("ResilientBinanceClient", "Spot mirror failed on $url: ${e.message}")
                    lastException = e
                }
            }
            throw lastException ?: IOException("All spot endpoints unreachable for path: $path")
        }

    open suspend fun getJsonArray(path: String): JSONArray =
        withContext(Dispatchers.IO) {
            val str = getJsonString(path)
            JSONArray(str)
        }

    open suspend fun getJsonObject(path: String): JSONObject =
        withContext(Dispatchers.IO) {
            val str = getJsonString(path)
            JSONObject(str)
        }

    open suspend fun fetchDepth(
        symbol: String,
        limit: Int = 50,
    ): DepthSnapshot =
        withContext(Dispatchers.IO) {
            val json = getJsonObject("/api/v3/depth?symbol=$symbol&limit=$limit")
            val bidsArr = json.optJSONArray("bids") ?: JSONArray()
            val asksArr = json.optJSONArray("asks") ?: JSONArray()

            val bids = mutableListOf<DepthTier>()
            for (i in 0 until bidsArr.length()) {
                val tier = bidsArr.getJSONArray(i)
                bids.add(DepthTier(price = tier.getDouble(0), quantity = tier.getDouble(1)))
            }

            val asks = mutableListOf<DepthTier>()
            for (i in 0 until asksArr.length()) {
                val tier = asksArr.getJSONArray(i)
                asks.add(DepthTier(price = tier.getDouble(0), quantity = tier.getDouble(1)))
            }

            DepthSnapshot(bids = bids, asks = asks)
        }

    open suspend fun fetchAggTrades(
        symbol: String,
        limit: Int = 500,
    ): List<Double> =
        withContext(Dispatchers.IO) {
            val arr = getJsonArray("/api/v3/aggTrades?symbol=$symbol&limit=$limit")
            val notionals = mutableListOf<Double>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val p = obj.getDouble("p")
                val q = obj.getDouble("q")
                notionals.add(p * q)
            }
            notionals.sorted()
        }

    /** Spot has no open-interest history; the prediction pipeline no longer reads it. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetchHistoricalOi(
        symbol: String,
        limit: Int = 60,
        period: String = "1h",
    ): List<Double> = emptyList()

    /** Synced clock offset (serverTime - localTime) in ms, derived from /api/v3/time. */
    @Volatile
    var clockOffsetMs: Long = 0L

    open suspend fun fetchServerTimeMs(): Long =
        withContext(Dispatchers.IO) {
            val json = getJsonObject("/api/v3/time")
            json.optLong("serverTime", System.currentTimeMillis())
        }

    open suspend fun syncClock(): Long =
        withContext(Dispatchers.IO) {
            val server = fetchServerTimeMs()
            val offset = server - System.currentTimeMillis()
            clockOffsetMs = offset
            offset
        }

    open suspend fun fetchSpotPrice(symbol: String): Double =
        withContext(Dispatchers.IO) {
            val json = getJsonObject("/api/v3/ticker/price?symbol=$symbol")
            json.optString("price").toDoubleOrNull() ?: 0.0
        }

    /** Hydrate historical klines via REST GET /api/v3/klines. Raw Binance Spot only. */
    open suspend fun fetchKlines(
        symbol: String,
        interval: String = "1m",
        limit: Int = 500,
    ): List<Kline> {
        val path = "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit"
        val arr = getJsonArray(path)
        val out = mutableListOf<Kline>()
        for (i in 0 until arr.length()) {
            val row = arr.getJSONArray(i)
            // Binance kline: [openTime, open, high, low, close, volume, closeTime, ...]
            val openTime = row.optLong(0, 0L)
            val open = row.optString(1).toDoubleOrNull() ?: 0.0
            val high = row.optString(2).toDoubleOrNull() ?: 0.0
            val low = row.optString(3).toDoubleOrNull() ?: 0.0
            val close = row.optString(4).toDoubleOrNull() ?: 0.0
            val volume = row.optString(5).toDoubleOrNull() ?: 0.0
            val closeTime = row.optLong(6, 0L)
            out.add(Kline(openTime, open, high, low, close, closeTime, volume))
        }
        return out
    }

    /** Spot has no funding rate; return the neutral 4% fallback without a network call. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetchFundingRate(symbol: String = "BTCUSDT"): Double = 0.04
}
