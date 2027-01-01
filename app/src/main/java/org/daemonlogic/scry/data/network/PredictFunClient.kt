package org.daemonlogic.scry.data.network

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.daemonlogic.scry.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Typed market round resolved from Predict.fun rounds. */
data class RoundMatch(
    val marketId: String,
    val slug: String,
    val startPrice: Double? = null,
    val endPrice: Double? = null,
    val endsAtMs: Long,
    val symbol: String? = null,
    val intervalSeconds: Int? = null,
) {
    /** Alias for [startPrice], which is Predict.fun's venue start price. */
    val venueStartPrice: Double? get() = startPrice

    /** Alias for [endPrice], which is Predict.fun's venue final price. */
    val venueFinalPrice: Double? get() = endPrice
}

/** HTTP failure carrying status, body, and optional API/rate-limit metadata. */
class PredictFunHttpException(
    val statusCode: Int,
    val body: String = "",
    val apiCode: String? = null,
    val retryAfterMs: Long? = null,
    message: String = "HTTP $statusCode from Predict.fun",
) : IOException(message)

/**
 * A prediction-market quote compared with Scry's Chronos-3 Spot Up probability.
 *
 * The market side comes from Predict.fun. The Spot side is passed in by the caller,
 * so this class never reaches into the Chronos pipeline or the Room candle cache.
 */
data class PredictionMarketSnapshot(
    val marketId: String,
    val marketImpliedUpProb: Double,
    val chronosSpotUpProb: Double,
    val updateTimestampMs: Long,
    val endsAtMs: Long? = null,
    val status: String? = null,
    val decimalPrecision: Int? = null,
    val feeRateBps: Int? = null,
    val upBestBid: Double? = null,
    val upBestAsk: Double? = null,
    val downBestBid: Double? = null,
    val downBestAsk: Double? = null,
    val marketImpliedDownProb: Double? = null,
) {
    /** Positive when the market prices Up higher than Chronos-3 does. */
    val edge: Double get() = marketImpliedUpProb - chronosSpotUpProb
}

/**
 * Predict.fun reader kept separate from Binance Spot REST and the Chronos-3 model.
 *
 * REST is used for round sync and reconnect recovery. The WebSocket carries live
 * `predictTopOfBook/{marketId}` frames. Frames older than the newest seen timestamp
 * are discarded, and emissions are throttled so the UI cannot be flooded.
 */
open class PredictFunClient(
    private val apiKey: String = BuildConfig.PREDICT_FUN_API_KEY.trim(),
    private val seriesCatalogDao: org.daemonlogic.scry.data.db.SeriesCatalogDao? = null,
    private val restBase: String = REST_BASE,
) {
    companion object {
        const val REST_BASE = "https://api.predict.fun"
        const val WS_BASE = "wss://ws.predict.fun/ws"

        private const val TAG = "PredictFunClient"
        internal const val SERIES_CACHE_MS = 600_000L
        const val ROUND_MATCH_TOLERANCE_MS = 30_000L
        const val NEGATIVE_CACHE_MS = 60_000L
        const val EMPTY_SERIES_RETRY_MS = 60_000L

        fun normalizeBaseAsset(raw: String): String =
            org.daemonlogic.scry.data.network
                .normalizeBaseAsset(raw)

        fun baseSymbol(raw: String): String = normalizeBaseAsset(raw)

        /** Pure cache-TTL check used by tests and the catalog loader. */
        fun isSeriesCacheFresh(
            fetchedAtMs: Long,
            nowMs: Long,
            ttlMs: Long = SERIES_CACHE_MS,
        ): Boolean = fetchedAtMs > 0L && nowMs - fetchedAtMs in 0 until ttlMs

        private const val THROTTLE_MS = 250L

        private val END_TIME_KEYS =
            listOf("endsAt", "endsAtMs", "endTime", "endTimeMs", "closeTime", "expiresAt")
        private val START_TIME_KEYS =
            listOf("startsAt", "startsAtMs", "startTime", "startTimeMs", "startAt", "startAtMs", "openTime", "beginAt", "beginTime", "beginTimeMs")
    }

    val isConfigured: Boolean get() = apiKey.isNotBlank()

    /** Test seam for setting stale series lookup state. */
    internal fun setLastSeriesLookupResultForTest(value: SeriesLookupResult?) {
        lastSeriesLookupResult = value
    }

    /** Test seam for clearing round lookup state. */
    internal fun setLastRoundLookupResultForTest(value: SeriesLookupResult?) {
        lastRoundLookupResult = value
    }

    /** Test seam for reading round lookup state. */
    internal fun lastRoundLookupResultForTest(): SeriesLookupResult? = lastRoundLookupResult

    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    private val _snapshot = MutableStateFlow<PredictionMarketSnapshot?>(null)
    open val snapshot: StateFlow<PredictionMarketSnapshot?> = _snapshot.asStateFlow()

    val isSeriesCacheStale: Boolean get() = seriesCacheStale

    private var webSocket: WebSocket? = null
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var marketId: String = ""
    private var userClosed: Boolean = false
    private var suppressReconnect: Boolean = false
    private var reconnectJob: Job? = null
    private var reconnectAttempt: Int = 0
    internal var activeLookupKey: String? = null
    var lastRoundLookupResult: SeriesLookupResult? = null
        private set
    internal var lastRoundRejectReason: String? = null
        private set
    internal var lastQuoteRejectReason: String? = null
        private set
    private var seriesCacheStale: Boolean = false
    private val seriesCatalogMutex = Mutex()
    private val negativeCache = mutableMapOf<String, Pair<SeriesLookupResult, Long>>()
    private var seriesEmptyRetryAtMs: Long = 0L
    private var chronosSpotUpProb: Double = 0.5

    /** Last (asset, horizon) resolution result; exposed for typed unavailable states. */
    var lastSeriesLookupResult: SeriesLookupResult? = null
        private set
    private var lastSeenTimestampMs: Long = 0L
    private var lastEmitMs: Long = 0L

    /** Returns true when a mid-flight lookup key no longer matches the active one. */
    fun isLookupStale(lookupKey: String): Boolean = activeLookupKey != lookupKey

    /** `GET /v1/series/{slug}/rounds` — active rounds and their `endsAt` countdowns. */
    suspend fun fetchRounds(slug: String): JSONArray = JSONArray(rest("/v1/series/$slug/rounds"))

    /** `GET /v1/markets/{id}` — precision, fee rate and status. */
    suspend fun fetchMarket(id: String): JSONObject = JSONObject(rest("/v1/markets/$id"))

    /** `GET /v1/markets/{id}/quote` — initial snapshot and reconnect recovery. */
    suspend fun fetchQuote(id: String): JSONObject = JSONObject(rest("/v1/markets/$id/quote"))

    /**
     * Market id of the series round for [symbol] that closes at [roundEndMs], read
     * from the series list and `GET /v1/series/{slug}/rounds`. Returns null when no
     * round closes at that time, so the caller never subscribes to an invented id.
     */

    /**
     * Resolve the Predict.fun market id for [symbol]'s round ending at [roundEndMs].
     *
     * The series catalog is loaded first and gated through [PredictSeriesResolver];
     * `/v1/series/{slug}/rounds` is called only on [SeriesLookupResult.Matched].
     * Unsupported assets/horizons short-circuit before any URL is built and never
     * count as HTTP errors. In-flight lookups are ignored when the (asset, horizon)
     * pair changes mid-flight.
     */
    suspend fun resolveMarketId(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): RoundMatch? = resolveRoundMatch(symbol, horizon, roundEndMs)

    suspend fun resolveRound(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): RoundMatch? = resolveRoundMatch(symbol, horizon, roundEndMs)

    open suspend fun resolveRoundMatch(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): RoundMatch? =
        resolveRoundResult(symbol, horizon, roundEndMs).let { result ->
            (result as? SeriesLookupResult.Resolved)?.round
        }

    suspend fun resolveActiveRound(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): RoundMatch? = resolveRoundMatch(symbol, horizon, roundEndMs)

    suspend fun resolveMarketRound(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): RoundMatch? = resolveRoundMatch(symbol, horizon, roundEndMs)

    open suspend fun resolveRoundResult(
        symbol: String,
        horizon: String,
        roundEndMs: Long,
    ): SeriesLookupResult {
        if (!isConfigured) {
            Log.w(TAG, "MISSING_API_KEY: isConfigured=false")
            val result = SeriesLookupResult.MissingApiKey("Predict.fun API key is not configured")
            lastRoundLookupResult = result
            return result
        }
        if (symbol.isBlank() || roundEndMs <= 0L) {
            Log.w(TAG, "INVALID_PARAMS: symbol='$symbol' roundEndMs=$roundEndMs")
            val result = SeriesLookupResult.InvalidParams("symbol='$symbol' roundEndMs=$roundEndMs")
            lastRoundLookupResult = result
            return result
        }
        val normalizedSymbol = normalizeBaseAsset(symbol)
        val horizonSeconds = horizonSecondsOf(horizon)
        val roundEndNormMs = roundEndMs.asEpochMillis()
        // Cache misses per exact round, not per symbol+horizon. An expired round lookup
        // must never hide a live round for the same symbol and horizon.
        val negativeKey = "$normalizedSymbol|$horizonSeconds|$roundEndNormMs"
        val nowMs = System.currentTimeMillis()
        negativeCache[negativeKey]?.let { (cached, expiresAtMs) ->
            if (nowMs <= expiresAtMs && expiresAtMs - nowMs <= NEGATIVE_CACHE_MS) {
                if (BuildConfig.DEBUG) Log.d(TAG, "NEGATIVE_CACHE_HIT: key=$negativeKey")
                lastRoundLookupResult = cached
                return cached
            }
        }
        val lookupKey = "$normalizedSymbol|${horizon.trim()}|$roundEndNormMs"
        activeLookupKey = lookupKey
        val seriesResult = resolveSeries(normalizedSymbol, horizonSeconds)
        when (seriesResult) {
            is SeriesLookupResult.UnsupportedAsset -> Log.w(TAG, "UNSUPPORTED_ASSET: symbol='$symbol' horizon='$horizon'")
            is SeriesLookupResult.UnsupportedHorizon -> Log.w(TAG, "UNSUPPORTED_HORIZON: symbol='$symbol' horizon='$horizon'")
            is SeriesLookupResult.NoActiveRound -> Log.w(TAG, "NO_ACTIVE_ROUND: symbol='$symbol' horizon='$horizon'")
            else -> { }
        }
        if (seriesResult !is SeriesLookupResult.Matched) {
            lastRoundLookupResult = seriesResult
            if (seriesResult is SeriesLookupResult.UnsupportedAsset || seriesResult is SeriesLookupResult.UnsupportedHorizon || seriesResult is SeriesLookupResult.NoActiveRound) {
                negativeCache[negativeKey] = seriesResult to (System.currentTimeMillis() + NEGATIVE_CACHE_MS)
            }
            return seriesResult
        }
        val matched = seriesResult
        val payload =
            try {
                rest("/v1/series/${matched.slug}/rounds")
            } catch (e: PredictFunHttpException) {
                Log.w(TAG, "HTTP ${e.statusCode} fetching rounds: ${e.body}")
                val result =
                    if (e.statusCode == 401 || e.statusCode == 403) {
                        SeriesLookupResult.AuthError(e.statusCode, e.body, e.apiCode)
                    } else {
                        SeriesLookupResult.FetchError(e.statusCode, e.body, e.apiCode, e)
                    }
                lastRoundLookupResult = result
                return result
            } catch (e: IOException) {
                Log.w(TAG, "IOException fetching rounds: ${e.message}")
                val result = SeriesLookupResult.FetchError(null, e.message.orEmpty(), null, e)
                lastRoundLookupResult = result
                return result
            }
        val round = resolveMarketIdFromRounds(payload, symbol, roundEndMs, horizon)
        if (round == null) {
            val reason = lastRoundRejectReason ?: "no open round for symbol=$normalizedSymbol horizonSeconds=$horizonSeconds roundEndMs=$roundEndNormMs"
            Log.w(TAG, "PREDICT_NO_OPEN_ROUND symbol=$normalizedSymbol horizonSeconds=$horizonSeconds roundEndMs=$roundEndNormMs reason=$reason")
            val result = SeriesLookupResult.NoActiveRound(normalizedSymbol, horizonSeconds, reason)
            lastRoundLookupResult = result
            negativeCache[negativeKey] = result to (System.currentTimeMillis() + NEGATIVE_CACHE_MS)
            return result
        }
        if (BuildConfig.DEBUG) {
            Log.d(
                TAG,
                "PREDICT_DEBUG resolved: symbol=$normalizedSymbol horizonSeconds=$horizonSeconds slug=${matched.slug} marketId=${round.marketId} endsAtMs=${round.endsAtMs}",
            )
        }
        val result = SeriesLookupResult.Resolved(matched.slug, matched.intervalSeconds, round)
        lastRoundLookupResult = result
        return result
    }

    /** Resolve an (asset, horizon) pair through the strict resolver (suspending catalog load). */
    suspend fun resolveSeries(
        asset: String,
        horizon: String,
    ): SeriesLookupResult =
        try {
            loadSeriesCatalog()
            val catalog = seriesCache.map { toSeriesDescriptor(it) }
            val result = PredictSeriesResolver(catalog).resolve(asset, horizonSecondsOf(horizon))
            lastSeriesLookupResult = result
            when (result) {
                is SeriesLookupResult.UnsupportedAsset -> Log.w(TAG, "UNSUPPORTED_ASSET: asset='$asset' horizon='$horizon'")
                is SeriesLookupResult.UnsupportedHorizon -> Log.w(TAG, "UNSUPPORTED_HORIZON: asset='$asset' horizon='$horizon'")
                is SeriesLookupResult.NoActiveRound -> Log.w(TAG, "NO_ACTIVE_ROUND: asset='$asset' horizon='$horizon'")
                is SeriesLookupResult.Matched -> { }
                else -> { }
            }
            result
        } catch (e: PredictFunHttpException) {
            val result = if (e.statusCode == 401 || e.statusCode == 403) SeriesLookupResult.AuthError(e.statusCode, e.body, e.apiCode) else SeriesLookupResult.FetchError(e.statusCode, e.body, e.apiCode, e)
            lastSeriesLookupResult = result
            result
        } catch (e: IOException) {
            val result = SeriesLookupResult.FetchError(null, e.message.orEmpty(), null, e)
            lastSeriesLookupResult = result
            result
        }

    /** Resolve an (asset, horizonSeconds) pair through the strict resolver (suspending catalog load). */
    suspend fun resolveSeries(
        asset: String,
        horizonSeconds: Int,
    ): SeriesLookupResult =
        try {
            loadSeriesCatalog()
            val catalog = seriesCache.map { toSeriesDescriptor(it) }
            val result = PredictSeriesResolver(catalog).resolve(normalizeBaseAsset(asset), horizonSeconds)
            lastSeriesLookupResult = result
            when (result) {
                is SeriesLookupResult.UnsupportedAsset -> Log.w(TAG, "UNSUPPORTED_ASSET: asset='$asset' horizonSeconds=$horizonSeconds")
                is SeriesLookupResult.UnsupportedHorizon -> Log.w(TAG, "UNSUPPORTED_HORIZON: asset='$asset' horizonSeconds=$horizonSeconds")
                is SeriesLookupResult.NoActiveRound -> Log.w(TAG, "NO_ACTIVE_ROUND: asset='$asset' horizonSeconds=$horizonSeconds")
                is SeriesLookupResult.Matched -> { }
                else -> { }
            }
            result
        } catch (e: PredictFunHttpException) {
            val result = if (e.statusCode == 401 || e.statusCode == 403) SeriesLookupResult.AuthError(e.statusCode, e.body, e.apiCode) else SeriesLookupResult.FetchError(e.statusCode, e.body, e.apiCode, e)
            lastSeriesLookupResult = result
            result
        } catch (e: IOException) {
            val result = SeriesLookupResult.FetchError(null, e.message.orEmpty(), null, e)
            lastSeriesLookupResult = result
            result
        }

    /** Predict.fun series of [symbol], with the [horizon] series tried first. */
    private suspend fun loadSeriesCatalog() =
        seriesCatalogMutex.withLock {
            val now = System.currentTimeMillis()
            val dao = seriesCatalogDao
            if (dao != null && (seriesCache.isEmpty() || !isSeriesCacheFresh(seriesCacheAtMs, now))) {
                val cached = runCatching { dao.getAll() }.getOrNull().orEmpty()
                val validCached =
                    cached.mapNotNull { row ->
                        if (row.slug.isBlank()) null else SeriesEntry(row.slug, row.symbol, row.intervalSeconds.toLong(), isActive = row.isActive)
                    }
                if (validCached.isNotEmpty()) {
                    val fetchedAtMsList =
                        validCached.mapNotNull { entry -> cached.firstOrNull { it.slug == entry.slug }?.fetchedAtMs }
                    val fetchedAt = fetchedAtMsList.maxOrNull() ?: cached.maxOfOrNull { it.fetchedAtMs } ?: 0L
                    if (isSeriesCacheFresh(fetchedAt, now)) {
                        seriesCache = validCached
                        seriesCacheAtMs = fetchedAt
                        seriesCacheStale = false
                        Log.d(TAG, "SERIES_CACHE_HIT: entries=${validCached.size}")
                    }
                }
            }
            if (seriesCache.isEmpty() && now < seriesEmptyRetryAtMs) {
                if (BuildConfig.DEBUG) Log.d(TAG, "SERIES_EMPTY_RETRY_WAIT")
                return@withLock
            }
            if (seriesCache.isNotEmpty() && isSeriesCacheFresh(seriesCacheAtMs, now)) {
                return@withLock
            }
            if (seriesCache.isEmpty() && isSeriesCacheFresh(seriesCacheAtMs, now, EMPTY_SERIES_RETRY_MS)) {
                return@withLock
            }
            Log.d(TAG, "SERIES_NETWORK_FETCH: /v1/series")
            val payload =
                try {
                    rest("/v1/series")
                } catch (e: IOException) {
                    Log.w(TAG, "IOException fetching series: ${e.message}")
                    if (seriesCache.isNotEmpty()) {
                        seriesCacheStale = true
                        Log.w(TAG, "SERIES_STALE_FALLBACK: entries=${seriesCache.size}")
                        return@withLock
                    }
                    throw e
                }
            val parsed = parseSeries(payload)
            if (parsed.isEmpty()) {
                seriesEmptyRetryAtMs = now + EMPTY_SERIES_RETRY_MS
                Log.w(TAG, "SERIES_EMPTY_RESPONSE: retry in ${EMPTY_SERIES_RETRY_MS}ms")
                return@withLock
            }
            seriesCache = parsed
            seriesCacheAtMs = now
            seriesEmptyRetryAtMs = 0L
            seriesCacheStale = false
            if (dao != null) {
                runCatching {
                    dao.replaceAll(
                        seriesCache.map {
                            org.daemonlogic.scry.data.db.SeriesCatalogEntity(
                                slug = it.slug,
                                symbol = it.symbol,
                                intervalSeconds = it.horizonSeconds.toInt(),
                                isActive = it.isActive,
                                fetchedAtMs = now,
                            )
                        },
                    )
                }
            }
        }

    private fun parseSeries(payload: String): List<SeriesEntry> {
        val array = dataArray(payload) ?: return emptyList()
        val entries = mutableListOf<SeriesEntry>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val slug = obj.optString("slug").takeIf { it.isNotBlank() } ?: continue
            val rawInterval = obj.optLong("intervalSeconds", 0L)
            val hintedInterval = intervalSecondsFromSlug(slug)
            val interval =
                if (rawInterval > 0L && (hintedInterval == 0 || hintedInterval == rawInterval.toInt())) {
                    rawInterval
                } else if (hintedInterval > 0) {
                    hintedInterval.toLong()
                } else {
                    rawInterval
                }
            val symbol =
                obj.optString("symbol").takeIf { it.isNotBlank() }
                    ?: baseSymbolFromSlug(slug)
            val marketVariant =
                obj.optString("marketVariant").takeIf { it.isNotBlank() }
                    ?: obj.optString("variant").takeIf { it.isNotBlank() }
            val isActive =
                if (obj.has("active")) {
                    obj.optBoolean("active", true)
                } else if (obj.has("isActive")) {
                    obj.optBoolean("isActive", true)
                } else {
                    true
                }
            entries +=
                SeriesEntry(
                    slug = slug,
                    symbol = symbol,
                    horizonSeconds = interval,
                    marketVariant = marketVariant,
                    isActive = isActive,
                )
        }
        return entries
    }

    /** Matching logic for the rounds payload, split out so it has no network side effects. */
    internal fun resolveMarketIdFromRounds(
        payload: String,
        symbol: String,
        roundEndMs: Long,
        horizon: String = "",
    ): RoundMatch? {
        val wanted = normalizeBaseAsset(symbol)
        val roundEndMsNorm = roundEndMs.asEpochMillis()
        lastRoundRejectReason = null
        val horizonSeconds = horizonSecondsOf(horizon)
        val requestedStartMsNorm =
            if (horizonSeconds > 0) roundEndMsNorm - horizonSeconds * 1000L else null
        val rejectReasons = mutableListOf<String>()
        // Log every candidate (accepted or rejected) with its identity fields so a stale or
        // wrong round can be traced back to its source.
        val allCandidates = roundCandidates(payload)
        val assetMatched =
            allCandidates.filter { candidate ->
                val isOpenLikeStatus = { value: String? ->
                    val normalized = value?.trim()?.uppercase(java.util.Locale.US).orEmpty()
                    normalized == "OPEN" ||
                        normalized == "REGISTERED" ||
                        normalized == "ACTIVE" ||
                        normalized == "TRADING" ||
                        normalized == "LIVE"
                }
                val statusOk =
                    isOpenLikeStatus(candidate.roundStatus) ||
                        isOpenLikeStatus(candidate.tradingStatus)
                val slug = candidate.seriesSlug?.lowercase(java.util.Locale.US).orEmpty()
                val feed = candidate.priceFeedSymbol?.let { normalizeBaseAsset(it) }.orEmpty()
                val assetOk =
                    (slug.isNotBlank() && (slug.startsWith(wanted.lowercase(java.util.Locale.US)) || slug.contains(wanted.lowercase(java.util.Locale.US) + "-updown"))) ||
                        (feed.isNotBlank() && feed == wanted) ||
                        (candidate.symbol != null && normalizeBaseAsset(candidate.symbol!!) == wanted)
                val variantOk =
                    candidate.marketVariant == null ||
                        candidate.marketVariant.equals("CRYPTO_UP_DOWN", ignoreCase = true)
                val slugOk =
                    slug.isBlank() || !slug.contains("-updown") || slug.startsWith(wanted.lowercase(java.util.Locale.US))
                val statusRejected =
                    candidate.status != null &&
                        (
                            candidate.status.equals("CLOSED", ignoreCase = true) ||
                                candidate.status.equals("RESOLVED", ignoreCase = true) ||
                                candidate.status.equals("SETTLED", ignoreCase = true)
                        )
                val rejectReason =
                    when {
                        !statusOk || statusRejected -> "status(status=${candidate.status.orEmpty()},round=${candidate.roundStatus.orEmpty()},trading=${candidate.tradingStatus.orEmpty()})"
                        !variantOk -> "variant(${candidate.marketVariant.orEmpty()})"
                        !assetOk -> "asset(slug=$slug,feed=$feed,symbol=${candidate.symbol.orEmpty()})"
                        !slugOk -> "slug($slug)"
                        else -> null
                    }
                if (rejectReason != null && openLikeCandidate(candidate)) {
                    Log.w(
                        TAG,
                        "ROUND_REJECT roundId=${candidate.id} slug=${candidate.seriesSlug.orEmpty()} status=${candidate.status.orEmpty()} " +
                            "roundStatus=${candidate.roundStatus.orEmpty()} tradingStatus=${candidate.tradingStatus.orEmpty()} " +
                            "startsAt=${candidate.startsAtMs ?: -1L} endsAt=${candidate.endsAtMs ?: -1L} " +
                            "requestedEndsAt=$roundEndMsNorm reason=$rejectReason",
                    )
                    rejectReasons += "roundId=${candidate.id}:$rejectReason"
                }
                Log.d(
                    TAG,
                    "ROUND_CANDIDATE roundId=${candidate.id} slug=${candidate.seriesSlug.orEmpty()} status=${candidate.status.orEmpty()} " +
                        "roundStatus=${candidate.roundStatus.orEmpty()} tradingStatus=${candidate.tradingStatus.orEmpty()} " +
                        "startsAt=${candidate.startsAtMs ?: -1L} endsAt=${candidate.endsAtMs ?: -1L} " +
                        "venueStartPrice=${candidate.startPrice} decision=${rejectReason?.let { "REJECTED($it)" } ?: "ACCEPTED(status/asset)"}",
                )
                if (!statusOk) return@filter false
                if (statusRejected) return@filter false
                if (!variantOk) return@filter false
                if (!assetOk) return@filter false
                if (!slugOk) return@filter false
                if (slug.isNotBlank() && slug.contains("-updown") && !slug.startsWith(wanted.lowercase(java.util.Locale.US))) return@filter false
                true
            }
        // Exact identity matching: round end (and start when known) must match exactly.
        val matches =
            assetMatched.mapNotNull { candidate ->
                val endsAt = candidate.endsAtMs
                if (endsAt == null) {
                    rejectReasons += "roundId=${candidate.id}:missing_endsAt"
                    return@mapNotNull null
                }
                if (endsAt != roundEndMsNorm) {
                    val deltaMs = endsAt - roundEndMsNorm
                    Log.w(
                        TAG,
                        "ROUND_IDENTITY_REJECT roundId=${candidate.id} slug=${candidate.seriesSlug.orEmpty()} reason=endsAt_mismatch candidateEndsAt=$endsAt requestedEndsAt=$roundEndMsNorm deltaMs=$deltaMs",
                    )
                    rejectReasons += "roundId=${candidate.id}:endsAt_mismatch(deltaMs=$deltaMs)"
                    return@mapNotNull null
                }
                val candidateStart = candidate.startsAtMs?.let { it.asEpochMillis() }
                if (candidateStart != null && requestedStartMsNorm != null && candidateStart != requestedStartMsNorm) {
                    val deltaMs = candidateStart - requestedStartMsNorm
                    Log.w(
                        TAG,
                        "ROUND_IDENTITY_REJECT roundId=${candidate.id} slug=${candidate.seriesSlug.orEmpty()} reason=startsAt_mismatch candidateStartsAt=$candidateStart requestedStartsAt=$requestedStartMsNorm deltaMs=$deltaMs",
                    )
                    rejectReasons += "roundId=${candidate.id}:startsAt_mismatch(deltaMs=$deltaMs)"
                    return@mapNotNull null
                }
                candidate
            }
        if (matches.isEmpty() && assetMatched.isNotEmpty()) {
            val closest = assetMatched.mapNotNull { c -> c.endsAtMs?.let { e -> c to kotlin.math.abs(e - roundEndMsNorm) } }.minByOrNull { it.second }
            if (closest != null) {
                Log.w(
                    TAG,
                    "NO_ROUND_WITHIN_TOLERANCE: roundEndMs=$roundEndMs closestEndsAt=${closest.first.endsAtMs} deltaMs=${closest.second}",
                )
            } else {
                Log.w(TAG, "NO_ROUND_WITHIN_TOLERANCE: roundEndMs=$roundEndMs no candidates with endsAt")
            }
        }
        val selected =
            matches.firstOrNull { it.symbol != null && normalizeBaseAsset(it.symbol!!) == wanted && wanted.isNotBlank() }
                ?: matches.firstOrNull()?.takeIf { wanted.isNotBlank() }
        // Log accepted candidate.
        if (selected != null) {
            Log.d(
                TAG,
                "ROUND_SELECTED roundId=${selected.id} slug=${selected.seriesSlug.orEmpty()} status=${selected.status.orEmpty()} " +
                    "startsAt=${selected.startsAtMs ?: -1L} endsAt=${selected.endsAtMs ?: -1L} venueStartPrice=${selected.startPrice}",
            )
        } else {
            val rejectSummary =
                when {
                    rejectReasons.isNotEmpty() -> rejectReasons.distinct().take(4).joinToString(";")
                    allCandidates.isEmpty() -> "no_candidates_in_payload"
                    else -> "no_open_candidate_matched_asset"
                }
            lastRoundRejectReason = rejectSummary
            Log.w(
                TAG,
                "ROUND_UNMATCHED symbol=$wanted horizon=$horizon roundEndMs=$roundEndMsNorm requestedStartsAt=${requestedStartMsNorm ?: -1L} candidates=${allCandidates.size} reason=$rejectSummary",
            )
        }
        return selected?.let { candidate ->
            RoundMatch(
                marketId = candidate.id,
                slug = candidate.seriesSlug.orEmpty(),
                startPrice = candidate.startPrice,
                endPrice = candidate.endPrice,
                endsAtMs = candidate.endsAtMs ?: roundEndMsNorm,
                symbol = wanted,
                intervalSeconds = null,
            )
        }
    }

    /**
     * Subscribe to `predictTopOfBook/{marketId}` and compare it with [spotUpProb].
     * Does nothing when no API key is set.
     */
    open fun connect(
        marketId: String,
        spotUpProb: Double,
    ) {
        if (!isConfigured || marketId.isBlank()) return
        this.marketId = marketId
        this.chronosSpotUpProb = spotUpProb.coerceIn(0.0, 1.0)
        lastSeenTimestampMs = 0L
        lastEmitMs = 0L
        userClosed = false
        reconnectAttempt = 0
        reconnectJob?.cancel()
        reconnectJob = null
        // Keep the last good snapshot so a reconnect or rollover never blanks the strip.
        suppressReconnect = true
        closeSocket()
        suppressReconnect = false

        openSocket()
    }

    /** Open (or reopen) the WebSocket for the current [marketId] and seed a REST quote. */
    private fun openSocket() {
        val boundMarketId = marketId
        if (boundMarketId.isBlank()) return

        // OkHttp negotiates permessage-deflate automatically; apiKey is sent via query param and header.
        val url = "$WS_BASE?apiKey=$apiKey"
        val request =
            Request
                .Builder()
                .url(url)
                .header("x-api-key", apiKey)
                .build()

        val socket =
            client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        reconnectAttempt = 0
                        // Subscribe using the official request shape: method/subscribe/requestId/params.
                        val subscribe =
                            JSONObject()
                                .put("method", "subscribe")
                                .put("requestId", 1)
                                .put("params", JSONArray().put("predictTopOfBook/$boundMarketId"))
                        webSocket.send(subscribe.toString())

                        // Seed the first quote from REST so the strip fills before the first frame arrives.
                        scope.launch {
                            if (this@PredictFunClient.marketId != boundMarketId) return@launch
                            val payload =
                                try {
                                    fetchQuote(boundMarketId)
                                } catch (e: PredictFunHttpException) {
                                    Log.w(TAG, "QUOTE_REST_FAILED marketId=$boundMarketId status=${e.statusCode} apiCode=${e.apiCode.orEmpty()}")
                                    return@launch
                                } catch (e: IOException) {
                                    Log.w(TAG, "QUOTE_REST_FAILED marketId=$boundMarketId reason=${e.message.orEmpty()}")
                                    return@launch
                                }
                            if (this@PredictFunClient.marketId != boundMarketId) return@launch
                            val data =
                                payload.optJSONObject("data")
                                    ?: payload.takeIf { it.has("bestBid") || it.has("bestAsk") || it.has("outcomes") }
                            if (data == null) {
                                lastQuoteRejectReason = "quote_no_data"
                                Log.w(TAG, "QUOTE_REJECT marketId=$boundMarketId reason=quote_no_data payload=${payload.toString().take(200)}")
                                return@launch
                            }
                            runCatching { publishSnapshot(data) }
                                .onFailure { Log.w(TAG, "QUOTE_REJECT marketId=$boundMarketId reason=malformed message=${it.message}") }
                        }
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        handleFrame(webSocket, text)
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        Log.d(TAG, "WebSocket failure: ${t.message}")
                        scheduleReconnect()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        if (suppressReconnect || userClosed) return
                        scheduleReconnect()
                    }
                },
            )
        webSocket = socket
    }

    /** Reconnect with backoff after a close we did not start. */
    private fun scheduleReconnect(immediate: Boolean = false) {
        if (userClosed) return
        reconnectJob?.cancel()
        reconnectJob = null
        if (immediate) reconnectAttempt = 0
        val attempt = reconnectAttempt
        val waitMs =
            if (attempt == 0) 0L else minOf(1000L * (1L shl (attempt - 1)), 10000L)
        val jitterMs = if (attempt == 0) 0L else (Math.random() * 500.0).toLong()
        reconnectAttempt = attempt + 1
        reconnectJob =
            scope.launch {
                val delayMs = waitMs + jitterMs
                if (delayMs > 0L) delay(delayMs)
                if (!isActive || userClosed) return@launch
                suppressReconnect = true
                closeSocket()
                suppressReconnect = false
                openSocket()
            }
    }

    /** Resubscribe after a server-requested reconnect. */
    private fun reconnectNow() {
        reconnectAttempt = 0
        scheduleReconnect(immediate = true)
    }

    /**
     * Publish one top-of-book frame. Frames older than the newest seen frame are dropped
     * and emissions are throttled, so the UI cannot be flooded.
     */
    private fun publishSnapshot(data: JSONObject) {
        val ts =
            data
                .optLong("updateTimestampMs", 0L)
                .takeIf { it > 0L }
                ?: data.optLong("timestamp", 0L).takeIf { it > 0L }
                ?: data.optLong("ts", 0L).takeIf { it > 0L }
                ?: System.currentTimeMillis()

        if (ts < lastSeenTimestampMs) return
        lastSeenTimestampMs = ts

        val snapshot = snapshotFromPayload(data, marketId, chronosSpotUpProb, ts) ?: return

        val now = System.currentTimeMillis()
        if (now - lastEmitMs < THROTTLE_MS) return
        lastEmitMs = now

        _snapshot.value = snapshot
    }

    /**
     * Parses one quote payload into a snapshot without touching socket state.
     *
     * Side identity is preserved: `Up`/`Yes` maps only to the Up quotes and
     * `Down`/`No` only to the Down quotes, even when the outcomes array arrives in
     * reverse order or with an extreme 93.50 / 6.50 book.
     */
    internal fun snapshotFromPayload(
        data: JSONObject,
        fallbackMarketId: String = "",
        chronosSpotUpProb: Double = 0.5,
        defaultTimestampMs: Long = System.currentTimeMillis(),
    ): PredictionMarketSnapshot? {
        val ts =
            data
                .optLong("updateTimestampMs", 0L)
                .takeIf { it > 0L }
                ?: data.optLong("timestamp", 0L).takeIf { it > 0L }
                ?: data.optLong("ts", 0L).takeIf { it > 0L }
                ?: defaultTimestampMs
        val quotes = outcomeQuotes(data)
        val resolvedMarketId = data.optString("marketId", fallbackMarketId)
        // Prefer a real outcome-derived value. A single-sided quote still emits so the
        // view model can reject it fail-closed and log the partial state.
        val upProb =
            quotes.upMid
                ?: quotes.upAsk
                ?: quotes.upBid
                ?: upProbOf(data)
        if (upProb == null) {
            lastQuoteRejectReason = "empty_book"
            Log.w(
                TAG,
                "QUOTE_REJECT marketId=$resolvedMarketId reason=empty_book " +
                    "bestBid=${data.has("bestBid")} bestAsk=${data.has("bestAsk")} " +
                    "outcomes=${data.optJSONArray("outcomes")?.length() ?: -1}",
            )
            return null
        }
        val missingSide =
            when {
                quotes.upAsk == null -> "missing_up_ask"
                quotes.downAsk == null -> "missing_down_ask"
                else -> null
            }
        lastQuoteRejectReason = missingSide
        if (missingSide != null) {
            Log.w(
                TAG,
                "QUOTE_PARTIAL marketId=$resolvedMarketId reason=$missingSide " +
                    "upBid=${quotes.upBid} upAsk=${quotes.upAsk} downBid=${quotes.downBid} downAsk=${quotes.downAsk}",
            )
        }
        val rawEndsAt =
            data.optLong("endsAt", 0L).takeIf { it > 0L }
                ?: data.optLong("endsAtMs", 0L).takeIf { it > 0L }
        val endsAtMs =
            rawEndsAt?.let { raw ->
                if (raw in 1..99_999_999_999L) raw * 1000L else raw
            }
        return PredictionMarketSnapshot(
            marketId = data.optString("marketId", fallbackMarketId),
            marketImpliedUpProb = upProb.coerceIn(0.0, 1.0),
            chronosSpotUpProb = chronosSpotUpProb,
            updateTimestampMs = ts,
            endsAtMs = endsAtMs,
            status = data.optString("status").takeIf { it.isNotBlank() },
            decimalPrecision = data.optInt("decimalPrecision", -1).takeIf { it >= 0 },
            feeRateBps = data.optInt("feeRateBps", -1).takeIf { it >= 0 },
            upBestBid = quotes.upBid,
            upBestAsk = quotes.upAsk,
            downBestBid = quotes.downBid,
            downBestAsk = quotes.downAsk,
            marketImpliedDownProb = quotes.downMid,
        )
    }

    /**
     * Up probability of a frame. Predict.fun sends only a top of book, so the implied
     * probability is the mid of the Up side's best bid and best ask.
     */
    private fun upProbOf(data: JSONObject): Double? {
        for (key in listOf("marketImpliedUpProb", "impliedProb", "upProb", "probability")) {
            val direct = data.optDouble(key, Double.NaN)
            if (!direct.isNaN()) return direct
        }
        val bid = priceOf(data, "bestBid", "bestBidPrice", "bid", "bids", "bidPrice")
        val ask = priceOf(data, "bestAsk", "bestAskPrice", "ask", "asks", "askPrice")
        if (bid == null || ask == null || bid.isNaN() || ask.isNaN()) return null
        return (bid + ask) / 2.0
    }

    /** Quotes extracted from an `outcomes[]` payload (Up/Down best bid/ask). */
    private data class OutcomeQuotes(
        val upBid: Double? = null,
        val upAsk: Double? = null,
        val downBid: Double? = null,
        val downAsk: Double? = null,
    ) {
        val upMid: Double? get() = if (upBid != null && upAsk != null) (upBid + upAsk) / 2.0 else null
        val downMid: Double? get() = if (downBid != null && downAsk != null) (downBid + downAsk) / 2.0 else null
    }

    private enum class OutcomeSide { UP, DOWN, UNKNOWN }

    /** Side of one outcome; an explicit name beats the numeric indexSet so sides never flip. */
    private fun outcomeSide(
        name: String,
        indexSet: Int,
    ): OutcomeSide {
        val normalized = name.trim().lowercase(java.util.Locale.US)
        return when {
            normalized == "up" || normalized == "yes" || normalized == "higher" || normalized == "above" -> OutcomeSide.UP
            normalized == "down" || normalized == "no" || normalized == "lower" || normalized == "below" -> OutcomeSide.DOWN
            normalized.contains("down") -> OutcomeSide.DOWN
            normalized.contains("up") -> OutcomeSide.UP
            indexSet == 1 -> OutcomeSide.UP
            indexSet == 2 -> OutcomeSide.DOWN
            else -> OutcomeSide.UNKNOWN
        }
    }

    /** Parse `outcomes[]` (bestBid/bestAsk per outcome) by name or indexSet. */
    private fun outcomeQuotes(data: JSONObject): OutcomeQuotes {
        val outcomes = data.optJSONArray("outcomes")
        var upBid: Double? = null
        var upAsk: Double? = null
        var downBid: Double? = null
        var downAsk: Double? = null
        var matchedAnyOutcome = false
        if (outcomes != null) {
            for (i in 0 until outcomes.length()) {
                val outcome = outcomes.optJSONObject(i) ?: continue
                val name = outcome.optString("name")
                val indexSet = outcome.optInt("indexSet", -1)
                val bid = priceOf(outcome, "bestBid", "bestBidPrice", "bid", "bidPrice")
                val ask = priceOf(outcome, "bestAsk", "bestAskPrice", "ask", "askPrice")
                when (outcomeSide(name, indexSet)) {
                    OutcomeSide.UP -> {
                        matchedAnyOutcome = true
                        if (upBid == null) upBid = bid
                        if (upAsk == null) upAsk = ask
                    }
                    OutcomeSide.DOWN -> {
                        matchedAnyOutcome = true
                        if (downBid == null) downBid = bid
                        if (downAsk == null) downAsk = ask
                    }
                    OutcomeSide.UNKNOWN -> { }
                }
            }
        }
        // Only fall back to top-level fields when no explicit outcome side matched.
        if (!matchedAnyOutcome) {
            val topUpBid = priceOf(data, "upBestBid", "upBid", "yesBestBid", "yesBid")
            val topUpAsk = priceOf(data, "upBestAsk", "upAsk", "yesBestAsk", "yesAsk")
            val topDownBid = priceOf(data, "downBestBid", "downBid", "noBestBid", "noBid")
            val topDownAsk = priceOf(data, "downBestAsk", "downAsk", "noBestAsk", "noAsk")
            upBid = topUpBid ?: priceOf(data, "bestBid", "bestBidPrice", "bid", "bidPrice")
            upAsk = topUpAsk ?: priceOf(data, "bestAsk", "bestAskPrice", "ask", "askPrice")
            // Predict.fun quotes the book against outcome indexSet 1 (Up/Yes). The
            // Down/No side is the real complement of that book: bid = 1 - Up ask,
            // ask = 1 - Up bid. Missing Up levels still yield a missing Down level.
            downBid = topDownBid ?: upAsk?.let(::complementPrice)
            downAsk = topDownAsk ?: upBid?.let(::complementPrice)
        }
        return OutcomeQuotes(upBid = upBid, upAsk = upAsk, downBid = downBid, downAsk = downAsk)
    }

    /** Complement of one Yes/Up book level, rounded to six decimals as the venue documents. */
    private fun complementPrice(price: Double): Double = kotlin.math.round((1.0 - price) * 1_000_000.0) / 1_000_000.0

    /** Reads a top-of-book price whether it arrives as an object, a `[price, size]` array, or a bare number. */
    private fun priceOf(
        data: JSONObject,
        vararg keys: String,
    ): Double? {
        for (key in keys) {
            if (!data.has(key)) continue
            val raw = data.opt(key)
            when (raw) {
                is Number -> return raw.toDouble()
                is JSONObject -> {
                    val price = raw.optDouble("price", Double.NaN)
                    if (!price.isNaN()) return price
                    val p = raw.optDouble("p", Double.NaN)
                    if (!p.isNaN()) return p
                }
                is JSONArray -> {
                    if (raw.length() > 0) {
                        val first = raw.opt(0)
                        when (first) {
                            is Number -> return first.toDouble()
                            is JSONArray -> {
                                if (first.length() > 0) {
                                    val v = first.opt(0)
                                    if (v is Number) return v.toDouble()
                                    v.toString().toDoubleOrNull()?.let { return it }
                                }
                            }
                            is JSONObject -> {
                                val price = first.optDouble("price", Double.NaN)
                                if (!price.isNaN()) return price
                            }
                            else -> first?.toString()?.toDoubleOrNull()?.let { return it }
                        }
                    }
                }
                else -> raw?.toString()?.toDoubleOrNull()?.let { return it }
            }
        }
        // Fall back to nested bids/asks arrays.
        for (key in listOf("bids", "asks")) {
            // handled above via keys when present
        }
        return null
    }

    open fun disconnect() {
        userClosed = true
        reconnectJob?.cancel()
        reconnectJob = null
        suppressReconnect = true
        closeSocket()
        suppressReconnect = false
        scope.cancel()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        // Retain the last valid snapshot across reconnects/rollovers; do not blank the UI.
    }

    private fun closeSocket() {
        try {
            webSocket?.close(1000, "client disconnect")
        } catch (_: Exception) {
        }
        webSocket = null
    }

    private fun handleFrame(
        socket: WebSocket,
        text: String,
    ) {
        try {
            val root = JSONObject(text)
            val type = root.optString("type").lowercase(java.util.Locale.US)
            val topic = root.optString("topic")

            // Server heartbeat: {"type":"M","topic":"heartbeat","data":<ts>}. Echo its data back.
            if (topic.equals("heartbeat", ignoreCase = true)) {
                val data = root.opt("data")
                val echo = JSONObject().put("method", "heartbeat").put("data", data)
                socket.send(echo.toString())
                return
            }
            // Reconnect notice: {"type":"M","topic":"system","data":{"event":"reconnect",...}}.
            if (topic.equals("system", ignoreCase = true)) {
                val data = root.optJSONObject("data")
                if (data?.optString("event") == "reconnect") {
                    reconnectNow()
                }
                return
            }
            // Subscribe/unsubscribe responses: {"type":"R","requestId":..,"success":..}.
            if (type == "r") {
                if (!root.optBoolean("success", true)) {
                    val err = root.optJSONObject("error")
                    Log.d(TAG, "Request ${root.optInt("requestId")} failed: ${err?.optString("message")}")
                }
                return
            }
            // Topic messages carry the payload under "data".
            val data = root.optJSONObject("data") ?: root
            publishSnapshot(data)
        } catch (e: Exception) {
            Log.d(TAG, "Ignoring malformed frame: ${e.message}")
        }
    }

    private fun openLikeCandidate(candidate: RoundCandidate): Boolean =
        listOf(candidate.roundStatus, candidate.tradingStatus, candidate.status)
            .map { it?.trim()?.uppercase(java.util.Locale.US).orEmpty() }
            .any { it == "OPEN" || it == "REGISTERED" || it == "ACTIVE" || it == "TRADING" || it == "LIVE" }

    private data class RoundCandidate(
        val id: String,
        val endsAtMs: Long?,
        val startsAtMs: Long? = null,
        val symbol: String?,
        val seriesSlug: String? = null,
        val marketVariant: String? = null,
        val status: String? = null,
        val roundStatus: String? = null,
        val tradingStatus: String? = null,
        val priceFeedSymbol: String? = null,
        val variantData: JSONObject? = null,
        val startPrice: Double? = null,
        val endPrice: Double? = null,
    )

    /** Maps a cached series entry to the strict resolver's descriptor. */
    private fun toSeriesDescriptor(entry: SeriesEntry): SeriesDescriptor =
        SeriesDescriptor(
            slug = entry.slug,
            symbol =
                entry.symbol.takeIf { it.isNotBlank() } ?: baseSymbolFromSlug(entry.slug),
            intervalSeconds =
                if (entry.horizonSeconds > 0L) {
                    entry.horizonSeconds.toInt()
                } else {
                    intervalSecondsFromSlug(entry.slug)
                },
            isActive = entry.isActive,
            marketVariant = entry.marketVariant,
        )

    /** Parse a trailing interval hint such as `5m` or `1h` from a slug. */
    private fun intervalSecondsFromSlug(slug: String): Int {
        val match = Regex("(\\d+)\\s*(m|min|h|d)", RegexOption.IGNORE_CASE).find(slug) ?: return 0
        val value = match.groupValues[1].toIntOrNull() ?: return 0
        return when (match.groupValues[2].lowercase()) {
            "m", "min" -> value * 60
            "h" -> value * 3600
            "d" -> value * 86400
            else -> value
        }
    }

    private fun baseSymbolFromSlug(slug: String): String {
        val core = slug.substringBefore("-updown").substringBefore("-")
        return normalizeBaseAsset(core)
    }

    private fun horizonSecondsOf(horizon: String): Int {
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

    private data class SeriesEntry(
        val slug: String,
        val symbol: String,
        val horizonSeconds: Long,
        val marketVariant: String? = null,
        val isActive: Boolean = true,
    )

    private var seriesCache: List<SeriesEntry> = emptyList()
    internal var seriesCacheAtMs: Long = 0L

    /** Flattens the rounds payload into market candidates, whatever the wrapper looks like. */
    private fun roundCandidates(payload: String): List<RoundCandidate> {
        val array = dataArray(payload) ?: return emptyList()
        val candidates = mutableListOf<RoundCandidate>()
        for (i in 0 until array.length()) {
            val round = array.optJSONObject(i) ?: continue
            val markets = round.optJSONArray("markets")
            if (markets == null || markets.length() == 0) {
                val roundId = marketIdOf(round) ?: continue
                candidates += roundCandidateOf(round, round)
                continue
            }
            for (j in 0 until markets.length()) {
                val market = markets.optJSONObject(j) ?: continue
                val marketId = marketIdOf(market) ?: continue
                candidates += roundCandidateOf(market, round)
            }
        }
        return candidates
    }

    private fun roundCandidateOf(
        market: JSONObject,
        round: JSONObject,
    ): RoundCandidate {
        val vd = market.optJSONObject("variantData") ?: round.optJSONObject("variantData")
        return RoundCandidate(
            id = marketIdOf(market) ?: marketIdOf(round) ?: "",
            endsAtMs = endsAtMsOf(market) ?: endsAtMsOf(round),
            startsAtMs = startsAtMsOf(market) ?: startsAtMsOf(round),
            symbol = symbolOf(market) ?: symbolOf(round),
            seriesSlug =
                market.optString("seriesSlug").takeIf { it.isNotBlank() }
                    ?: round.optString("seriesSlug").takeIf { it.isNotBlank() }
                    ?: market.optString("slug").takeIf { it.isNotBlank() }
                    ?: round.optString("slug").takeIf { it.isNotBlank() },
            marketVariant =
                market.optString("marketVariant").takeIf { it.isNotBlank() }
                    ?: round.optString("marketVariant").takeIf { it.isNotBlank() }
                    ?: vd?.optString("marketVariant")?.takeIf { it.isNotBlank() },
            roundStatus =
                round.optString("status").takeIf { it.isNotBlank() }
                    ?: market.optString("roundStatus").takeIf { it.isNotBlank() },
            tradingStatus =
                market.optString("tradingStatus").takeIf { it.isNotBlank() }
                    ?: round.optString("tradingStatus").takeIf { it.isNotBlank() }
                    ?: vd?.optString("tradingStatus")?.takeIf { it.isNotBlank() },
            status =
                round.optString("status").takeIf { it.isNotBlank() }
                    ?: market.optString("tradingStatus").takeIf { it.isNotBlank() }
                    ?: market.optString("status").takeIf { it.isNotBlank() },
            priceFeedSymbol =
                vd?.optString("priceFeedSymbol")?.takeIf { it.isNotBlank() }
                    ?: market.optString("priceFeedSymbol").takeIf { it.isNotBlank() }
                    ?: round.optString("priceFeedSymbol").takeIf { it.isNotBlank() },
            variantData = vd,
            startPrice = vd?.optDouble("startPrice", Double.NaN)?.takeIf { !it.isNaN() },
            endPrice = endPriceOf(market, round, vd),
        )
        // Open rounds have null startPrice/endPrice: keep Binance Spot as the live inference/chart
        // feed and mark oracleBasisOffsetUsd stale/unavailable instead of an unanchored offset.
    }

    private fun endPriceOf(
        market: JSONObject,
        round: JSONObject,
        vd: JSONObject?,
    ): Double? {
        val keys =
            listOf(
                "endPrice",
                "finalPrice",
                "closePrice",
                "end_price",
                "final_price",
                "close_price",
                "outcomePrice",
                "settlementPrice",
                "resolvedPrice",
                "end",
            )
        return listOf(vd, market, round).firstNotNullOfOrNull { obj ->
            keys.firstNotNullOfOrNull { key ->
                obj?.optDouble(key, Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
            }
        }
    }

    private fun dataArray(payload: String): JSONArray? {
        try {
            return JSONArray(payload)
        } catch (_: Exception) {
            // Not a bare array; check the wrapped shapes below.
        }
        val root =
            try {
                JSONObject(payload)
            } catch (_: Exception) {
                return null
            }
        return root.optJSONArray("data") ?: root.optJSONArray("rounds") ?: root.optJSONArray("results")
    }

    private fun marketIdOf(obj: JSONObject): String? =
        listOf("marketId", "market_id", "id", "slug", "marketSlug")
            .map { obj.optString(it) }
            .firstOrNull { it.isNotBlank() }

    private fun endsAtMsOf(obj: JSONObject): Long? =
        END_TIME_KEYS.firstNotNullOfOrNull { key ->
            if (obj.has(key)) timestampMs(obj.opt(key)) else null
        }

    private fun startsAtMsOf(obj: JSONObject): Long? =
        START_TIME_KEYS.firstNotNullOfOrNull { key ->
            if (obj.has(key)) timestampMs(obj.opt(key)) else null
        }

    private fun timestampMs(raw: Any?): Long? =
        when (raw) {
            is Number -> raw.toLong().asEpochMillis()
            is String ->
                raw.toLongOrNull()?.asEpochMillis()
                    ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            else -> null
        }

    /** Accepts both seconds and milliseconds since the epoch. */
    private fun Long.asEpochMillis(): Long = if (this in 1..99_999_999_999L) this * 1000L else this

    private fun symbolOf(obj: JSONObject): String? =
        rawSymbolOf(obj)
            ?: obj.optJSONObject("variantData")?.let { rawSymbolOf(it) }
            ?: obj.optJSONObject("variantDetails")?.let { rawSymbolOf(it) }

    private fun rawSymbolOf(obj: JSONObject): String? =
        listOf("symbol", "underlying", "asset", "ticker", "baseAsset", "coin", "priceFeedSymbol")
            .map { obj.optString(it) }
            .firstOrNull { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
            ?.let { normalizeBaseAsset(it) }
            ?.takeIf { it.isNotBlank() }

    private suspend fun rest(path: String): String =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("PREDICT_FUN_API_KEY is not set")
            val request =
                Request
                    .Builder()
                    .url(restBase + path)
                    .header("x-api-key", apiKey)
                    .header("Accept", "application/json")
                    .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiCode =
                        runCatching {
                            org.json
                                .JSONObject(body)
                                .optString("code")
                                .takeIf { it.isNotBlank() }
                                ?: org.json
                                    .JSONObject(body)
                                    .optString("error")
                                    .takeIf { it.isNotBlank() }
                        }.getOrNull()
                    val retryAfterMs =
                        response
                            .header("Retry-After")
                            ?.trim()
                            ?.toLongOrNull()
                            ?.times(1000L)
                    throw PredictFunHttpException(
                        statusCode = response.code,
                        body = body,
                        apiCode = apiCode,
                        retryAfterMs = retryAfterMs,
                        message = "HTTP ${response.code} from Predict.fun $path",
                    )
                }
                body
            }
        }
}
