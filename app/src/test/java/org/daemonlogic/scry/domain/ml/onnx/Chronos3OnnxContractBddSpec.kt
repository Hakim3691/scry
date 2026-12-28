package org.daemonlogic.scry.domain.ml.onnx

import org.junit.Assert.assertEquals
import org.junit.Test

class Chronos3OnnxContractBddSpec {
    @Test
    fun `chronos graph is univariate context to quantiles`() {
        assertEquals("context", Chronos3Adapter.INPUT_NAME)
        assertEquals(512, Chronos3Adapter.CONTEXT_LENGTH)
        assertEquals("quantiles", Chronos3Adapter.OUTPUT_NAME)
        assertEquals(64, Chronos3Adapter.MAX_HORIZON)
    }
}
