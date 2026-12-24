package org.daemonlogic.scry.domain

/**
 * Aligns prediction horizons to fixed wall-clock buckets and computes the
 * number of model steps remaining until a bucket closes.
 */
object BucketClockScheduler {
    /** Smallest multiple of [intervalMs] that is >= [nowMs]. */
    fun ceilToInterval(
        nowMs: Long,
        intervalMs: Long,
    ): Long {
        require(intervalMs > 0) { "intervalMs must be positive" }
        val remainder = nowMs % intervalMs
        return if (remainder == 0L) nowMs else nowMs + (intervalMs - remainder)
    }

    /** Milliseconds remaining until [endEpochMs], never negative. */
    fun remainingMs(
        endEpochMs: Long,
        nowMs: Long,
    ): Long = (endEpochMs - nowMs).coerceAtLeast(0L)

    /** Ceil(remainingMs / intervalMs), clamped to 1..64. */
    fun remainingSteps(
        endEpochMs: Long,
        nowMs: Long,
        intervalMs: Long,
    ): Int {
        require(intervalMs > 0) { "intervalMs must be positive" }
        val ms = remainingMs(endEpochMs, nowMs)
        val steps = (ms + intervalMs - 1) / intervalMs
        return steps.toInt().coerceIn(1, 64)
    }

    /** Convenience for a horizon bucket end. */
    fun bucketEnd(
        nowMs: Long,
        intervalMs: Long,
    ): Long = ceilToInterval(nowMs, intervalMs)
}
