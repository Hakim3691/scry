package org.daemonlogic.scry.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Dedicated Binance Spot WebSocket client with reconnect and exponential backoff. */
class BinanceSpotWebSocketClient {
    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()

    @Volatile
    private var activeSocket: WebSocket? = null

    private val closed = AtomicBoolean(false)

    fun priceFlow(symbol: String): Flow<Double> =
        callbackFlow {
            var backoffMs = 1_000L
            while (isActive) {
                val request =
                    Request
                        .Builder()
                        .url("wss://stream.binance.com:9443/stream?streams=${symbol.lowercase()}@ticker")
                        .build()
                val opened = CompletableDeferred<Boolean>()
                val closed = CompletableDeferred<Unit>()
                val webSocket: WebSocket =
                    client.newWebSocket(
                        request,
                        object : WebSocketListener() {
                            override fun onOpen(
                                webSocket: WebSocket,
                                response: Response,
                            ) {
                                opened.complete(true)
                            }

                            override fun onMessage(
                                webSocket: WebSocket,
                                text: String,
                            ) {
                                val json = JSONObject(text)
                                val data = json.optJSONObject("data") ?: json
                                val price = data.optString("c").toDoubleOrNull()
                                if (price != null && price > 0.0) {
                                    trySend(price)
                                    backoffMs = 1_000L
                                }
                            }

                            override fun onFailure(
                                webSocket: WebSocket,
                                t: Throwable,
                                response: Response?,
                            ) {
                                if (!opened.isCompleted) opened.complete(false)
                                if (!closed.isCompleted) closed.complete(Unit)
                            }

                            override fun onClosed(
                                webSocket: WebSocket,
                                code: Int,
                                reason: String,
                            ) {
                                if (!closed.isCompleted) closed.complete(Unit)
                            }
                        },
                    )

                activeSocket = webSocket
                val ok =
                    try {
                        withTimeoutOrNull(10_000L) { opened.await() } ?: false
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        webSocket.cancel()
                        throw e
                    }
                if (!ok) {
                    webSocket.cancel()
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    continue
                }
                backoffMs = 1_000L
                try {
                    closed.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    webSocket.cancel()
                    throw e
                }
                webSocket.cancel()
                delay(backoffMs)
            }
            awaitClose { }
        }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        activeSocket?.cancel()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
