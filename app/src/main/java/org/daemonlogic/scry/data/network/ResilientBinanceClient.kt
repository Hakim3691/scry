package org.daemonlogic.scry.data.network

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.daemonlogic.scry.data.local.CandleDao
import org.daemonlogic.scry.data.local.CandleEntity
import org.daemonlogic.scry.domain.quant.DepthSnapshot
import org.daemonlogic.scry.domain.quant.DepthTier
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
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
    val quoteVolume: Double = 0.0,
    val takerBuyQuoteVolume: Double = 0.0,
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
open class ResilientBinanceClient(
    /** Persistent Room candle cache. Null keeps an in-memory cache for tests and previews. */
    private val candleDao: CandleDao? = null,
    /** Clock seam so cache TTL and delta windows are testable. */
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        private const val TAG = "ResilientBinanceClient"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
        private const val MAX_DELTA_PAGES = 8
        private const val CLOCK_SYNC_TTL_MS = 5L * 60L * 1000L
    }

    private data class StoredKline(
        val kline: Kline,
        val fetchedAtMs: Long,
    )

    // Single-flight per (symbol, interval) so concurrent startup/coin-switch requests
    // share one fetch instead of downloading the same history twice.
    private val klineLocks = ConcurrentHashMap<String, Mutex>()
    private val memoryKlines = ConcurrentHashMap<String, MutableMap<Long, StoredKline>>()

    private fun lockFor(key: String): Mutex = klineLocks.computeIfAbsent(key) { Mutex() }

    private fun intervalMs(interval: String): Long =
        when (interval.trim().lowercase()) {
            "1m" -> 60_000L
            "5m" -> 300_000L
            "15m" -> 900_000L
            "30m" -> 1_800_000L
            "1h" -> 3_600_000L
            "1d" -> 86_400_000L
            else -> 60_000L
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

    private fun queryParams(path: String): Map<String, String> =
        path
            .substringAfter("?", "")
            .split("&")
            .mapNotNull { part ->
                val key = part.substringBefore("=", "").trim()
                if (key.isBlank()) null else key to part.substringAfter("=", "")
            }.toMap()

    private fun inferredCacheKey(
        endpoint: String,
        params: Map<String, String>,
    ): String =
        when {
            endpoint.startsWith("/api/v3/klines") -> "${params["symbol"].orEmpty()}|${params["interval"].orEmpty()}|klines"
            endpoint.startsWith("/api/v3/depth") -> "${params["symbol"].orEmpty()}|depth"
            endpoint.startsWith("/api/v3/ticker/price") -> "${params["symbol"].orEmpty()}|ticker_price"
            endpoint.startsWith("/api/v3/ticker/24hr") -> "${params["symbol"] ?: "ALL"}|ticker_24hr"
            endpoint.startsWith("/api/v3/exchangeInfo") -> "ALL|exchangeInfo"
            endpoint.startsWith("/api/v3/time") -> "server|time"
            else -> "direct"
        }

    private fun logDataApi(
        action: String,
        path: String,
        cacheKey: String,
        ttlRemainingMs: Long,
        reason: String,
        bytes: Long = 0L,
        status: String = "-",
        host: String = "-",
    ) {
        val endpoint = path.substringBefore("?").ifBlank { path }
        val query = path.substringAfter("?", "")
        val params = queryParams(path)
        Log.d(
            TAG,
            "DATA_API action=$action endpoint=$endpoint query=$query " +
                "limit=${params["limit"] ?: "-"} startTime=${params["startTime"] ?: "-"} " +
                "endTime=${params["endTime"] ?: "-"} cacheKey=$cacheKey " +
                "ttlRemainingMs=$ttlRemainingMs reason=$reason bytes=$bytes status=$status host=$host",
        )
    }

    suspend fun getJsonString(path: String): String =
        withContext(Dispatchers.IO) {
            var lastException: Exception? = null
            val endpoint = path.substringBefore("?").ifBlank { path }
            val params = queryParams(path)
            val cacheKey = inferredCacheKey(endpoint, params)

            for (baseUrl in spotEndpoints) {
                val url = baseUrl + path
                val host = baseUrl.removePrefix("https://")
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
                                logDataApi(
                                    action = "request",
                                    path = path,
                                    cacheKey = cacheKey,
                                    ttlRemainingMs = -1L,
                                    reason = "network_request",
                                    bytes = body.toByteArray(Charsets.UTF_8).size.toLong(),
                                    status = response.code.toString(),
                                    host = host,
                                )
                                return@withContext body
                            } else {
                                val preview = body?.take(30) ?: "empty"
                                logDataApi(
                                    action = "request_failed",
                                    path = path,
                                    cacheKey = cacheKey,
                                    ttlRemainingMs = -1L,
                                    reason = "non_json_response",
                                    status = response.code.toString(),
                                    host = host,
                                )
                                lastException = IOException("Non-JSON HTML response ($preview) from $url")
                            }
                        } else {
                            logDataApi(
                                action = "request_failed",
                                path = path,
                                cacheKey = cacheKey,
                                ttlRemainingMs = -1L,
                                reason = "http_error",
                                status = response.code.toString(),
                                host = host,
                            )
                            val msg = "HTTP ${response.code} from spot mirror $url"
                            Log.d(TAG, msg)
                            lastException = IOException(msg)
                        }
                    }
                } catch (e: Exception) {
                    logDataApi(
                        action = "request_failed",
                        path = path,
                        cacheKey = cacheKey,
                        ttlRemainingMs = -1L,
                        reason = e.javaClass.simpleName,
                        host = host,
                    )
                    Log.d(TAG, "Spot mirror failed on $url: ${e.message}")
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

    @Volatile
    private var clockSyncedAtMs: Long = 0L

    open suspend fun syncClock(): Long =
        withContext(Dispatchers.IO) {
            val now = clock()
            if (clockSyncedAtMs > 0L && now - clockSyncedAtMs in 0 until CLOCK_SYNC_TTL_MS) {
                return@withContext clockOffsetMs
            }
            val server = fetchServerTimeMs()
            val offset = server - now
            clockOffsetMs = offset
            clockSyncedAtMs = now
            offset
        }

    open suspend fun fetchSpotPrice(symbol: String): Double =
        withContext(Dispatchers.IO) {
            val json = getJsonObject("/api/v3/ticker/price?symbol=$symbol")
            json.optString("price").toDoubleOrNull() ?: 0.0
        }

    private fun parseKlineArray(arr: JSONArray): List<Kline> {
        val out = ArrayList<Kline>(arr.length())
        for (i in 0 until arr.length()) {
            val row = arr.optJSONArray(i) ?: continue
            // Binance kline: [openTime, open, high, low, close, volume, closeTime, quoteVolume, ...]
            val openTime = row.optLong(0, 0L)
            val open = row.optString(1).toDoubleOrNull() ?: 0.0
            val high = row.optString(2).toDoubleOrNull() ?: 0.0
            val low = row.optString(3).toDoubleOrNull() ?: 0.0
            val close = row.optString(4).toDoubleOrNull() ?: 0.0
            val volume = row.optString(5).toDoubleOrNull() ?: 0.0
            val closeTime = row.optLong(6, 0L)
            val quoteVolume = row.optString(7).toDoubleOrNull() ?: 0.0
            val takerBuyQuoteVolume = row.optString(10).toDoubleOrNull() ?: 0.0
            if (openTime <= 0L) continue
            out.add(
                Kline(
                    openTime = openTime,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    closeTime = closeTime,
                    volume = volume,
                    quoteVolume = quoteVolume,
                    takerBuyQuoteVolume = takerBuyQuoteVolume,
                ),
            )
        }
        return out
    }

    /** A cache is fresh only when the newest bar was fetched recently and is still current. */
    private fun isKlineCacheFresh(
        now: Long,
        newest: StoredKline,
        stepMs: Long,
        ttlMs: Long,
    ): Boolean {
        val fetchedAgeMs = now - newest.fetchedAtMs
        val barAgeMs = now - newest.kline.openTime
        return fetchedAgeMs in 0 until ttlMs && barAgeMs in 0 until (ttlMs + stepMs)
    }

    private suspend fun readCachedKlines(
        symbol: String,
        interval: String,
    ): List<StoredKline> {
        val dao = candleDao
        if (dao != null) {
            return dao
                .getCandles(symbol, interval)
                .sortedBy { it.openTimeUtcMs }
                .map { entity ->
                    StoredKline(
                        kline =
                            Kline(
                                openTime = entity.openTimeUtcMs,
                                open = entity.open,
                                high = entity.high,
                                low = entity.low,
                                close = entity.close,
                                closeTime = entity.closeTimeUtcMs,
                                volume = entity.volume,
                                quoteVolume = entity.quoteVolume,
                            ),
                        fetchedAtMs = entity.fetchedAtMs,
                    )
                }
        }
        val map = memoryKlines["$symbol|$interval"] ?: return emptyList()
        return map.values.sortedBy { it.kline.openTime }
    }

    private suspend fun writeCachedKlines(
        symbol: String,
        interval: String,
        klines: List<Kline>,
        fetchedAtMs: Long,
    ) {
        if (klines.isEmpty()) return
        val stepMs = intervalMs(interval)
        val dao = candleDao
        if (dao != null) {
            dao.insertCandles(
                klines.map { k ->
                    CandleEntity(
                        id = "$symbol|$interval|${k.openTime}",
                        symbol = symbol,
                        interval = interval,
                        openTimeUtcMs = k.openTime,
                        closeTimeUtcMs = if (k.closeTime > 0L) k.closeTime else k.openTime + stepMs - 1L,
                        open = k.open,
                        high = k.high,
                        low = k.low,
                        close = k.close,
                        volume = k.volume,
                        quoteVolume = k.quoteVolume,
                        fetchedAtMs = fetchedAtMs,
                    )
                },
            )
            return
        }
        val map = memoryKlines.computeIfAbsent("$symbol|$interval") { ConcurrentHashMap() }
        klines.forEach { k -> map[k.openTime] = StoredKline(k, fetchedAtMs) }
    }

    private suspend fun fetchForwardDeltaInto(
        symbol: String,
        interval: String,
        latestOpenMs: Long,
        now: Long,
        merged: MutableMap<Long, StoredKline>,
        cacheKey: String,
        ttlRemainingMs: Long,
        maxPages: Int = MAX_DELTA_PAGES,
    ): List<Kline> {
        val stepMs = intervalMs(interval)
        val fetched = mutableListOf<Kline>()
        var start = latestOpenMs
        var pages = 0
        while (pages < maxPages) {
            pages++
            val missing = ((now - start) / stepMs).toInt().coerceAtLeast(1) + 1
            val limit = missing.coerceIn(1, 1000)
            val path =
                "/api/v3/klines?symbol=$symbol&interval=$interval" +
                    "&startTime=$start&limit=$limit"
            logDataApi("cache_miss", path, cacheKey, ttlRemainingMs, "forward_delta")
            val parsed = parseKlineArray(getJsonArray(path))
            if (parsed.isEmpty()) break
            parsed.forEach {
                merged[it.openTime] = StoredKline(it, now)
                fetched += it
            }
            val newest = parsed.maxOf { it.openTime }
            if (parsed.size < limit || newest >= now - stepMs) break
            if (newest <= start) break
            start = newest + stepMs
        }
        return fetched
    }

    private suspend fun fetchBackwardPagesInto(
        symbol: String,
        interval: String,
        windowStartMs: Long,
        oldestOpenMs: Long?,
        maxPages: Int,
        pageSize: Int,
        now: Long,
        merged: MutableMap<Long, StoredKline>,
        cacheKey: String,
        ttlRemainingMs: Long,
        auditReason: String,
    ): List<Kline> {
        val fetched = mutableListOf<Kline>()
        var endTime = oldestOpenMs?.let { it - 1L }
        var oldest = oldestOpenMs ?: Long.MAX_VALUE
        var pages = 0
        while (pages < maxPages && oldest > windowStartMs) {
            pages++
            val base = "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$pageSize"
            val path = if (endTime != null) "$base&endTime=$endTime" else base
            logDataApi("cache_miss", path, cacheKey, ttlRemainingMs, auditReason)
            val parsed = parseKlineArray(getJsonArray(path))
            if (parsed.isEmpty()) break
            parsed.forEach {
                merged[it.openTime] = StoredKline(it, now)
                fetched += it
            }
            val pageOldest = parsed.minOf { it.openTime }
            oldest = pageOldest
            if (pageOldest <= windowStartMs || parsed.size < pageSize) break
            if (endTime != null && pageOldest >= endTime) break
            endTime = pageOldest - 1L
        }
        return fetched
    }

    /**
     * Hydrate historical klines via REST GET /api/v3/klines. Raw Binance Spot only.
     *
     * A fresh Room/in-memory cache is reused without a request. A stale cache fetches
     * only the delta after the newest cached bar (including the forming bar) and merges
     * it, so a warm reload does not re-download the whole series. Concurrent calls for
     * the same (symbol, interval) share one request through a per-key lock.
     */
    open suspend fun fetchKlines(
        symbol: String,
        interval: String = "1m",
        limit: Int = 500,
    ): List<Kline> {
        val key = "$symbol|$interval"
        return lockFor(key).withLock {
            val now = clock()
            val stepMs = intervalMs(interval)
            val ttlMs = stepMs.coerceAtLeast(60_000L)
            val cached = readCachedKlines(symbol, interval)
            if (cached.isNotEmpty()) {
                val latest = cached.last()
                val ttlRemainingMs = (ttlMs - (now - latest.fetchedAtMs)).coerceAtLeast(0L)
                if (isKlineCacheFresh(now, latest, stepMs, ttlMs)) {
                    logDataApi(
                        "cache_hit",
                        "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
                        key,
                        ttlRemainingMs,
                        "fresh_newest_bar",
                    )
                    return@withLock cached.takeLast(limit).map { it.kline }
                }
                logDataApi(
                    "cache_miss",
                    "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit",
                    key,
                    ttlRemainingMs,
                    "stale_newest_bar",
                )
                val merged =
                    linkedMapOf<Long, StoredKline>().apply {
                        cached.forEach { put(it.kline.openTime, it) }
                    }
                val fetched =
                    try {
                        fetchForwardDeltaInto(symbol, interval, latest.kline.openTime, now, merged, key, ttlRemainingMs)
                    } catch (_: Exception) {
                        emptyList()
                    }
                if (fetched.isNotEmpty()) writeCachedKlines(symbol, interval, fetched, now)
                return@withLock merged.values
                    .sortedBy { it.kline.openTime }
                    .takeLast(limit)
                    .map { it.kline }
            }
            val path = "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$limit"
            logDataApi("cache_miss", path, key, -1L, "empty_cache_full_fetch")
            val parsed = parseKlineArray(getJsonArray(path))
            if (parsed.isNotEmpty()) writeCachedKlines(symbol, interval, parsed, now)
            parsed
        }
    }

    /**
     * Load a window of history with the same persistent TTL and delta-only policy.
     *
     * Used by the 30-day calibration walk: a warm launch reuses cached bars covering
     * [windowStartMs], backfills only missing older pages, and fetches only missing
     * forward bars. It never re-downloads a full window that is already cached.
     */
    open suspend fun fetchKlineHistory(
        symbol: String,
        interval: String,
        windowStartMs: Long,
        maxPages: Int = 8,
        pageSize: Int = 1000,
    ): List<Kline> {
        val key = "$symbol|$interval"
        return lockFor(key).withLock {
            val now = clock()
            val stepMs = intervalMs(interval)
            val ttlMs = stepMs.coerceAtLeast(60_000L)
            val cached = readCachedKlines(symbol, interval)
            val newest = cached.lastOrNull()
            val fresh = newest != null && isKlineCacheFresh(now, newest, stepMs, ttlMs)
            val coversWindow = cached.isNotEmpty() && cached.first().kline.openTime <= windowStartMs
            val historyBudgetBars = maxPages * pageSize
            val ttlRemainingMs = newest?.let { (ttlMs - (now - it.fetchedAtMs)).coerceAtLeast(0L) } ?: -1L
            val historyPath = "/api/v3/klines?symbol=$symbol&interval=$interval&limit=$pageSize"
            if (fresh && coversWindow) {
                logDataApi("cache_hit", historyPath, key, ttlRemainingMs, "fresh_covers_window")
                return@withLock cached
                    .filter { it.kline.openTime in windowStartMs..now }
                    .map { it.kline }
            }
            if (fresh && cached.size >= historyBudgetBars) {
                // The requested window is farther back than maxPages can ever reach.
                // Cached rows already fill that page budget, so do not start another
                // multi-megabyte older-page walk on every warm reload.
                logDataApi("cache_hit", historyPath, key, ttlRemainingMs, "fresh_history_page_budget_used")
                return@withLock cached
                    .filter { it.kline.openTime in windowStartMs..now }
                    .map { it.kline }
            }
            val merged =
                linkedMapOf<Long, StoredKline>().apply {
                    cached.forEach { put(it.kline.openTime, it) }
                }
            val fetched = mutableListOf<Kline>()
            try {
                if (cached.isEmpty()) {
                    fetched +=
                        fetchBackwardPagesInto(
                            symbol,
                            interval,
                            windowStartMs,
                            null,
                            maxPages,
                            pageSize,
                            now,
                            merged,
                            key,
                            ttlRemainingMs,
                            "empty_history_fetch",
                        )
                } else {
                    if (!coversWindow) {
                        if (cached.size >= historyBudgetBars) {
                            logDataApi("cache_skip", historyPath, key, ttlRemainingMs, "history_page_budget_used")
                        } else {
                            val remainingBars = historyBudgetBars - cached.size
                            val remainingPages =
                                ((remainingBars + pageSize - 1) / pageSize).coerceAtMost(maxPages)
                            if (remainingPages > 0) {
                                fetched +=
                                    fetchBackwardPagesInto(
                                        symbol,
                                        interval,
                                        windowStartMs,
                                        cached.first().kline.openTime,
                                        remainingPages,
                                        pageSize,
                                        now,
                                        merged,
                                        key,
                                        ttlRemainingMs,
                                        "backfill_missing_older_pages",
                                    )
                            }
                        }
                    }
                    if (!fresh) {
                        fetched +=
                            fetchForwardDeltaInto(
                                symbol,
                                interval,
                                cached.last().kline.openTime,
                                now,
                                merged,
                                key,
                                ttlRemainingMs,
                            )
                    }
                }
            } catch (_: Exception) {
                // Keep whatever cached history exists; callers see the covered subset.
            }
            if (fetched.isNotEmpty()) writeCachedKlines(symbol, interval, fetched, now)
            merged.values
                .sortedBy { it.kline.openTime }
                .filter { it.kline.openTime in windowStartMs..now }
                .map { it.kline }
        }
    }

    /** Spot has no funding rate; return the neutral 4% fallback without a network call. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetchFundingRate(symbol: String = "BTCUSDT"): Double = 0.04
}
