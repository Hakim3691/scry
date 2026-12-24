package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BucketClockSchedulerBddSpec {
    @Test
    fun `ceilToInterval aligns to boundary`() {
        assertEquals(60_000L, BucketClockScheduler.ceilToInterval(1L, 60_000L))
        assertEquals(120_000L, BucketClockScheduler.ceilToInterval(60_001L, 60_000L))
        assertEquals(60_000L, BucketClockScheduler.ceilToInterval(60_000L, 60_000L))
    }

    @Test
    fun `remainingSteps clamps to 64`() {
        assertEquals(1, BucketClockScheduler.remainingSteps(1000L, 0L, 60_000L))
        assertEquals(64, BucketClockScheduler.remainingSteps(10_000_000L, 0L, 60_000L))
    }
}
