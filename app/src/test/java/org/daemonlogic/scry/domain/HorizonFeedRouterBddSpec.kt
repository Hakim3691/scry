package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class HorizonFeedRouterBddSpec {
    @Test
    fun `one hour uses five minute feed`() {
        assertEquals(300_000L, HorizonFeedRouter.feedIntervalMs("1h"))
        assertEquals(60_000L, HorizonFeedRouter.feedIntervalMs("1m"))
    }

    @Test
    fun `steps clamp`() {
        assertEquals(64, HorizonFeedRouter.stepsForHorizon("1m", 10_000_000L))
    }
}
