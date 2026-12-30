package org.daemonlogic.scry.domain.ml.onnx

import kotlinx.coroutines.test.runTest
import org.daemonlogic.scry.domain.ml.TsfmInput
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OnnxTsfmForecasterFaultInjectionBddSpec {
    @Test
    fun `missing session returns null`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            forecaster.syncMountedModels(listOf("chronos"))
            assertNull(
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0, 4.0),
                    steps = 4,
                ),
            )
        }

    @Test
    fun `corrupt artifact leaves no session and forecast is null`() =
        runTest {
            val temp = File.createTempFile("bad", ".onnx")
            temp.writeText("not an onnx model")
            try {
                val forecaster = OnnxTsfmForecaster { temp }
                forecaster.syncMountedModels(listOf("chronos"))
                assertNull(
                    forecaster.forecast(
                        modelId = "chronos",
                        tfmInput = TsfmInput(),
                        closes = doubleArrayOf(1.0, 2.0, 3.0, 4.0),
                        steps = 4,
                    ),
                )
            } finally {
                temp.delete()
            }
        }

    @Test
    fun `null forecast is not treated as a value`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            val result =
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0, 4.0),
                    steps = 4,
                )
            assertNull(result)
        }
}
