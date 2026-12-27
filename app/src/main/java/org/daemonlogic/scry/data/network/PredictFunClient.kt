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
import java.util.concurrent.TimeUnit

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
class PredictFunClient(
    private val apiKey: String = BuildConfig.PREDICT_FUN_API_KEY,
) {
    companion object {
        const val REST_BASE = "https://api.predict.fun"
        const val WS_BASE = "wss://ws.predict.fun/ws"
        private const val TAG = "PredictFunClient"
        private const val HEARTBEAT_MS = 15_000L
        private const val THROTTLE_MS = 250L
    }

    val isConfigured: Boolean get() = apiKey.isNotBlank()

    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    private val _snapshot = MutableStateFlow<PredictionMarketSnapshot?>(null)
    val snapshot: StateFlow<PredictionMarketSnapshot?> = _snapshot.asStateFlow()

    private var webSocket: WebSocket? = null
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var heartbeatJob: Job? = null
    private var marketId: String = ""
    private var chronosSpotUpProb: Double = 0.5
    private var lastSeenTimestampMs: Long = 0L
    private var lastEmitMs: Long = 0L

    /** `GET /v1/series/{slug}/rounds` — active rounds and their `endsAt` countdowns. */
    suspend fun fetchRounds(slug: String): JSONArray = JSONArray(rest("/v1/series/$slug/rounds"))

    /** `GET /v1/markets/{id}` — precision, fee rate and status. */
    suspend fun fetchMarket(id: String): JSONObject = JSONObject(rest("/v1/markets/$id"))

    /** `GET /v1/markets/{id}/quote` — initial snapshot and reconnect recovery. */
    suspend fun fetchQuote(id: String): JSONObject = JSONObject(rest("/v1/markets/$id/quote"))

    /**
     * Subscribe to `predictTopOfBook/{marketId}` and compare it with [spotUpProb].
     * Does nothing when no API key is set.
     */
    fun connect(
        marketId: String,
        spotUpProb: Double,
    ) {
        if (!isConfigured || marketId.isBlank()) return
        this.marketId = marketId
        this.chronosSpotUpProb = spotUpProb.coerceIn(0.0, 1.0)
        lastSeenTimestampMs = 0L
        lastEmitMs = 0L
        closeSocket()

        val url = "$WS_BASE?apiKey=$apiKey"
        val request =
            Request
                .Builder()
                .url(url)
                .header("x-api-key", apiKey)
                .build()

        webSocket =
            client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        val subscribe =
                            JSONObject()
                                .put("type", "subscribe")
                                .put("channel", "predictTopOfBook/$marketId")
                        webSocket.send(subscribe.toString())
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
                    }
                },
            )

        heartbeatJob =
            scope.launch {
                while (isActive) {
                    delay(HEARTBEAT_MS)
                    webSocket?.send("""{"type":"heartbeat"}""")
                }
            }
    }

    fun disconnect() {
        closeSocket()
        scope.cancel()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        _snapshot.value = null
    }

    private fun closeSocket() {
        heartbeatJob?.cancel()
        heartbeatJob = null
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
            val type = root.optString("type").lowercase()

            // Echo the server heartbeat so the connection stays open.
            if (type == "ping" || type == "heartbeat") {
                socket.send("""{"type":"pong"}""")
                return
            }
            if (type == "pong") return

            val data = root.optJSONObject("data") ?: root
            val ts =
                data
                    .optLong("updateTimestampMs", 0L)
                    .takeIf { it > 0L }
                    ?: data.optLong("timestamp", 0L).takeIf { it > 0L }
                    ?: data.optLong("ts", 0L).takeIf { it > 0L }
                    ?: System.currentTimeMillis()

            if (ts < lastSeenTimestampMs) return
            lastSeenTimestampMs = ts

            val upProb =
                data
                    .optDouble("marketImpliedUpProb", Double.NaN)
                    .takeIf { !it.isNaN() }
                    ?: data.optDouble("impliedProb", Double.NaN).takeIf { !it.isNaN() }
                    ?: data.optDouble("upProb", Double.NaN).takeIf { !it.isNaN() }
                    ?: data.optDouble("probability", Double.NaN).takeIf { !it.isNaN() }
                    ?: return

            val now = System.currentTimeMillis()
            if (now - lastEmitMs < THROTTLE_MS) return
            lastEmitMs = now

            _snapshot.value =
                PredictionMarketSnapshot(
                    marketId = data.optString("marketId", marketId),
                    marketImpliedUpProb = upProb.coerceIn(0.0, 1.0),
                    chronosSpotUpProb = chronosSpotUpProb,
                    updateTimestampMs = ts,
                    endsAtMs = data.optLong("endsAt", 0L).takeIf { it > 0L },
                    status = data.optString("status").takeIf { it.isNotBlank() },
                    decimalPrecision = data.optInt("decimalPrecision", -1).takeIf { it >= 0 },
                    feeRateBps = data.optInt("feeRateBps", -1).takeIf { it >= 0 },
                )
        } catch (e: Exception) {
            Log.d(TAG, "Ignoring malformed frame: ${e.message}")
        }
    }

    private suspend fun rest(path: String): String =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("PREDICT_FUN_API_KEY is not set")
            val request =
                Request
                    .Builder()
                    .url(REST_BASE + path)
                    .header("x-api-key", apiKey)
                    .header("Accept", "application/json")
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} from Predict.fun $path")
                }
                response.body?.string().orEmpty()
            }
        }
}
