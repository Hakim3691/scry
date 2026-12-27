/**
 * BinanceProvider - ExchangeDataProvider implementation for Binance Spot.
 * Adapts ResilientBinanceClient and Binance WebSocket infrastructure to the
 * common ExchangeDataProvider contract. Primary provider for the Scry engine.
 *
 * Spec Ref: FR-004 §2, FR-005 §2, Gap §2 line 14
 */

package org.daemonlogic.scry.data.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.daemonlogic.scry.data.network.ResilientBinanceClient
import org.daemonlogic.scry.domain.data.AggTradeEvent
import org.daemonlogic.scry.domain.data.ExchangeDataProvider
import org.daemonlogic.scry.domain.data.FundingRateEvent
import org.daemonlogic.scry.domain.data.LiquidationEvent
import org.daemonlogic.scry.domain.data.OpenInterestEvent
import org.daemonlogic.scry.domain.data.TickerSnapshot
import org.daemonlogic.scry.domain.quant.DepthSnapshot
import org.daemonlogic.scry.domain.quant.KlineData
import java.util.*

class BinanceProvider(
    private val client: ResilientBinanceClient = ResilientBinanceClient(),
    private val wsManager: BinanceWebSocketManager = BinanceWebSocketManager(),
) : ExchangeDataProvider {
    // --- Watched symbols tracking ---
    private val _watchedSymbols = MutableStateFlow<List<String>>(emptyList())
    override val watchedSymbols: StateFlow<List<String>> = _watchedSymbols.asStateFlow()

    // --- Start/stop WebSocket streaming for a symbol ---
    fun startStreaming(symbol: String) {
        wsManager.startStreaming(symbol)
    }

    fun stopStreaming() {
        wsManager.stopStreaming()
    }

    // --- Ticker Snapshot ---
    override fun getTickerFlow(symbol: String): Flow<TickerSnapshot> =
        flow {
            try {
                val obj = client.getJsonObject("/api/v3/ticker/24hr?symbol=$symbol")
                emit(
                    TickerSnapshot(
                        symbol = symbol,
                        lastPrice = obj.getDouble("lastPrice"),
                        priceChangePercent = obj.getDouble("priceChangePercent"),
                        highPrice = obj.getDouble("highPrice"),
                        lowPrice = obj.getDouble("lowPrice"),
                        volume = obj.getDouble("volume"),
                        quoteVolume = obj.getDouble("quoteVolume"),
                        openPrice = obj.getDouble("openPrice"),
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            } catch (e: Exception) {
                // emit error state or retry logic
                emit(
                    TickerSnapshot(
                        symbol = symbol,
                        lastPrice = 0.0,
                        priceChangePercent = 0.0,
                        highPrice = 0.0,
                        lowPrice = 0.0,
                        volume = 0.0,
                        quoteVolume = 0.0,
                        openPrice = 0.0,
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            }
        }

    // --- Depth Flow (Order Book) ---
    // Binance Spot WebSocket depth20 stream: ${symbol}@depth20@100ms
    override fun getDepthFlow(symbol: String): Flow<DepthSnapshot> =
        flow {
            // Start streaming if not already active for this symbol
            startStreaming(symbol)

            // Convert WebSocket telemetry to DepthSnapshot flow
            val depthFlow =
                wsManager.telemetryFlow
                    .filter { it != null && it.symbol == symbol }
                    .distinctUntilChanged()
                    .map { telemetry ->
                        DepthSnapshot(
                            bids = telemetry!!.bids,
                            asks = telemetry.asks,
                            timestamp = telemetry.lastUpdateTimestamp,
                        )
                    }

            // Collect and emit from the transformed flow
            depthFlow.collect { emit(it) }
        }

    // --- Aggregate Trade Flow ---
    override fun getAggTradeFlow(symbol: String): Flow<AggTradeEvent> =
        flow {
            // Start streaming if not already active
            startStreaming(symbol)

            // Convert WebSocket channel to Flow using channel receive loop
            val channel = wsManager.aggTradeFlow
            while (true) {
                val event = channel.receive()
                if (event.symbol == symbol) {
                    emit(event)
                }
            }
        }

    // --- Funding Rate Flow ---
    override fun getFundingRateFlow(symbol: String): Flow<FundingRateEvent> =
        flow {
            try {
                val rate = client.fetchFundingRate(symbol)
                emit(
                    FundingRateEvent(
                        symbol = symbol,
                        fundingRate = rate,
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            } catch (e: Exception) {
                emit(
                    FundingRateEvent(
                        symbol = symbol,
                        fundingRate = 0.04, // 4% fallback Rf
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            }
        }

    // --- Liquidation Flow ---
    override fun getLiquidationFlow(symbol: String): Flow<LiquidationEvent> =
        flow {
            // Start streaming if not already active
            startStreaming(symbol)

            // Convert WebSocket channel to Flow using channel receive loop
            val channel = wsManager.liquidationFlow
            while (true) {
                val event = channel.receive()
                if (event.symbol == symbol) {
                    emit(event)
                }
            }
        }

    // --- Open Interest Flow ---
    override fun getOpenInterestFlow(symbol: String): Flow<OpenInterestEvent> =
        flow {
            // Start streaming if not already active
            startStreaming(symbol)

            // Convert WebSocket channel to Flow using channel receive loop
            val channel = wsManager.openInterestFlow
            while (true) {
                val oi = channel.receive()
                emit(
                    OpenInterestEvent(
                        symbol = symbol,
                        openInterest = oi,
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            }
        }

    // --- Kline Flow ---
    override fun getKlineFlow(
        symbol: String,
        interval: String,
    ): Flow<List<KlineData>> =
        flow {
            try {
                val arr = client.getJsonArray("/api/v3/klines?symbol=$symbol&interval=$interval&limit=500")
                val klines = mutableListOf<KlineData>()
                for (i in 0 until arr.length()) {
                    val k = arr.getJSONArray(i)
                    klines.add(
                        KlineData(
                            openTime = k.getLong(0),
                            open = k.getDouble(1),
                            high = k.getDouble(2),
                            low = k.getDouble(3),
                            close = k.getDouble(4),
                            volume = k.getDouble(5),
                            quoteVolume = k.getDouble(7),
                            takerBuyQuoteVolume = k.getDouble(10),
                        ),
                    )
                }
                emit(klines)
            } catch (e: Exception) {
                emit(emptyList<KlineData>())
            }
        }

    // --- Symbol availability ---
    override fun isSymbolActive(symbol: String): Boolean =
        runBlocking {
            try {
                val obj = client.getJsonObject("/api/v3/ticker/24hr?symbol=$symbol")
                obj.getDouble("lastPrice") > 0.0 && obj.getDouble("quoteVolume") > 1000000.0
            } catch (e: Exception) {
                false
            }
        }

    // --- Health check ---
    override fun checkHealth(): Boolean =
        runBlocking {
            try {
                // Ping a watched symbol (or BTCUSDT when nothing is watched yet).
                val symbol = _watchedSymbols.value.firstOrNull() ?: "BTCUSDT"
                val obj = client.getJsonObject("/api/v3/ticker/24hr?symbol=$symbol")
                obj.getDouble("lastPrice") > 0.0
            } catch (e: Exception) {
                false
            }
        }

    // --- Update watched symbols (called from repository screening) ---
    fun updateWatchedSymbols(symbols: List<String>) {
        _watchedSymbols.value = symbols
    }
}
