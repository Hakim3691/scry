package org.daemonlogic.scry.domain.ml.onnx

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class OnnxChronosEngineBddSpec {
    @Test
    fun `missing model fails closed`() {
        val engine = OnnxChronosEngine(File("/no/such/model.onnx"))
        assertFalse(engine.isAvailable())
        assertNull(engine.forecast(doubleArrayOf(1.0, 2.0, 3.0), 4))
    }
}
