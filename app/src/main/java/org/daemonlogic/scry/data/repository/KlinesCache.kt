package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.data.local.CandleDao
import org.daemonlogic.scry.data.local.CandleEntity

/**
 * Room-backed cache for Binance klines.
 *
 * Spec Ref: Scry PRD - Room klines cache.
 */
open class KlinesCache(
    private val dao: CandleDao? = null,
) {
    suspend fun getKlines(
        symbol: String,
        interval: String,
    ): List<CandleEntity> = dao?.getCandles(symbol, interval) ?: emptyList()

    suspend fun putKlines(
        symbol: String,
        interval: String,
        candles: List<CandleEntity>,
    ) {
        dao?.insertCandles(candles)
    }

    suspend fun latestFetchedAtMs(
        symbol: String,
        interval: String,
    ): Long? = dao?.getLatestFetchedAtMs(symbol, interval)

    suspend fun clear(
        symbol: String,
        interval: String,
    ) {
        dao?.clearCandles(symbol, interval)
    }

    fun isFresh(
        fetchedAtMs: Long?,
        nowMs: Long,
        ttlMs: Long,
    ): Boolean = fetchedAtMs != null && nowMs - fetchedAtMs in 0 until ttlMs
}
