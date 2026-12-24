package org.daemonlogic.scry.domain

/**
 * Routes a prediction horizon to the candle feed and model step count it uses.
 */
object HorizonFeedRouter {
    /** Wall-clock bucket size for the horizon. */
    fun bucketIntervalMs(horizon: String): Long =
        when (horizon.lowercase()) {
            "1m" -> 60_000L
            "5m" -> 300_000L
            "15m" -> 900_000L
            "30m" -> 1_800_000L
            "1h", "60m" -> 3_600_000L
            else -> 60_000L
        }

    /** Candle interval used to build the model context. */
    fun feedIntervalMs(horizon: String): Long = if (horizon.lowercase() == "1h" || horizon.lowercase() == "60m") 300_000L else 60_000L

    /** Maximum closed candles fetched for the context. */
    fun maxCandles(horizon: String): Int = 512

    /** Model steps for a remaining duration, clamped to 1..64. */
    fun modelSteps(
        remainingMs: Long,
        feedIntervalMs: Long,
    ): Int {
        require(feedIntervalMs > 0) { "feedIntervalMs must be positive" }
        val ms = remainingMs.coerceAtLeast(0L)
        val steps = (ms + feedIntervalMs - 1) / feedIntervalMs
        return steps.toInt().coerceIn(1, 64)
    }

    /** Convenience: steps for a horizon given its remaining milliseconds. */
    fun stepsForHorizon(
        horizon: String,
        remainingMs: Long,
    ): Int = modelSteps(remainingMs, feedIntervalMs(horizon))
}
