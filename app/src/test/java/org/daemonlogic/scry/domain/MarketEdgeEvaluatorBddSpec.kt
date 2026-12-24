package org.daemonlogic.scry.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketEdgeEvaluatorBddSpec {
    @Test
    fun `missing session fails closed`() {
        val r = MarketEdgeEvaluator.evaluate(false, 100.0, 100.0, 0.5)
        assertFalse(r.isTrade)
    }

    @Test
    fun `wide cone fails closed`() {
        val r = MarketEdgeEvaluator.evaluate(true, 100.0, 100.0, 0.5, spreadBuffer = 1.0)
        assertFalse(r.isTrade)
    }

    @Test
    fun `trade allowed when edge sufficient`() {
        val r = MarketEdgeEvaluator.evaluate(true, 110.0, 100.0, 0.8, marketYesAskPrice = 0.5, feeBuffer = 0.01, edgeThreshold = 0.1)
        assertTrue(r.isTrade)
    }
}
