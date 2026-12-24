package org.daemonlogic.scry.domain

import org.junit.Assert.assertTrue
import org.junit.Test

class QuantileProbabilityEstimatorBddSpec {
    @Test
    fun `pUp between 0 and 1`() {
        val q = doubleArrayOf(90.0, 92.0, 94.0, 96.0, 98.0, 100.0, 102.0, 104.0, 106.0)
        val r = QuantileProbabilityEstimator.estimate(q, 98.0)
        assertTrue(r.pUp in 0.0..1.0)
        assertTrue(r.pDown in 0.0..1.0)
    }
}
