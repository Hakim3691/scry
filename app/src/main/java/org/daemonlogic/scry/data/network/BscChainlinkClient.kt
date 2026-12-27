package org.daemonlogic.scry.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.TimeUnit

/**
 * Minimal Chainlink reader over a BSC JSON-RPC endpoint. Uses only OkHttp + org.json.
 * Gracefully returns null on any failure, timeout, or unconfigured feed.
 */
object BscChainlinkClient {
    /**
     * Off by default. When false, no RPC call is made and the caller gets a null round,
     * so an on-chain basis can never overwrite the Spot-derived oracle offset by accident.
     */
    @Volatile
    var enabled: Boolean = false

    private const val DEFAULT_RPC = "https://bsc-dataseed.binance.org/"
    private const val LATEST_ROUND_DATA_SELECTOR = "0xfeaf968c"
    private const val DECIMALS_SELECTOR = "0x313ce567"

    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

    /** Live Chainlink round: price plus the on-chain updatedAt timestamp (ms). */
    data class ChainlinkRound(
        val priceUsd: Double?,
        val updatedAtMs: Long?,
    )

    suspend fun readLatestPrice(
        feedAddress: String?,
        rpcUrl: String = DEFAULT_RPC,
    ): Double? = readLatestRound(feedAddress, rpcUrl).priceUsd

    suspend fun readLatestRound(
        feedAddress: String?,
        rpcUrl: String = DEFAULT_RPC,
    ): ChainlinkRound {
        if (!enabled || feedAddress.isNullOrBlank()) return ChainlinkRound(null, null)
        return withContext(Dispatchers.IO) {
            try {
                val decimals = readDecimals(feedAddress, rpcUrl) ?: 8
                val answer = readLatestAnswer(feedAddress, rpcUrl) ?: return@withContext ChainlinkRound(null, null)
                val updatedAt = readLatestUpdatedAtMs(feedAddress, rpcUrl)
                ChainlinkRound(answer.toDouble() / Math.pow(10.0, decimals.toDouble()), updatedAt)
            } catch (_: Exception) {
                ChainlinkRound(null, null)
            }
        }
    }

    private fun readLatestAnswer(
        feed: String,
        rpcUrl: String,
    ): BigInteger? {
        val result = ethCall(feed, LATEST_ROUND_DATA_SELECTOR, rpcUrl) ?: return null
        // latestRoundData returns 5 words; answer is the 2nd word.
        val hex = result.removePrefix("0x")
        if (hex.length < 64 * 2) return null
        val answerHex = hex.substring(64, 128)
        return BigInteger(answerHex, 16)
    }

    private fun readLatestUpdatedAtMs(
        feed: String,
        rpcUrl: String,
    ): Long? {
        val result = ethCall(feed, LATEST_ROUND_DATA_SELECTOR, rpcUrl) ?: return null
        val hex = result.removePrefix("0x")
        if (hex.length < 64 * 4) return null
        val updatedAtHex = hex.substring(64 * 3, 64 * 4)
        return try {
            BigInteger(updatedAtHex, 16).longValueExact() * 1000L
        } catch (_: Exception) {
            null
        }
    }

    private fun readDecimals(
        feed: String,
        rpcUrl: String,
    ): Int? {
        val result = ethCall(feed, DECIMALS_SELECTOR, rpcUrl) ?: return null
        val hex = result.removePrefix("0x").trimStart('0')
        if (hex.isEmpty()) return 0
        return hex.toIntOrNull(16)
    }

    private fun ethCall(
        to: String,
        data: String,
        rpcUrl: String,
    ): String? {
        return try {
            val payload =
                JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("method", "eth_call")
                    .put(
                        "params",
                        org.json
                            .JSONArray()
                            .put(JSONObject().put("to", to).put("data", data))
                            .put("latest"),
                    ).put("id", 1)
            val body = payload.toString().toRequestBody("application/json".toMediaType())
            val request =
                Request
                    .Builder()
                    .url(rpcUrl)
                    .post(body)
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val str = response.body?.string() ?: return null
                val json = JSONObject(str)
                if (json.has("error")) return null
                json.optString("result").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
