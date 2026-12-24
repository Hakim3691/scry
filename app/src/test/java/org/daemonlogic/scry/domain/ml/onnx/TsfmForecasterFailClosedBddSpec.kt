package org.daemonlogic.scry.domain.ml.onnx

import kotlinx.coroutines.test.runTest
import org.daemonlogic.scry.domain.ml.TsfmInput
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Fail-closed behaviour of [OnnxTsfmForecaster].
 *
 * Every error path (missing artifact, unmounted model, empty history, bad
 * tensor) must return null rather than fabricate a forecast, so the ensemble
 * simply excludes a model instead of inventing a signal for it.
 */
class TsfmForecasterFailClosedBddSpec {
    @Test
    fun `given no mounted models when forecast is requested then it returns null`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            assertNull(
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0),
                    steps = 4,
                ),
            )
        }

    @Test
    fun `given missing artifacts when models are synced then no session mounts and forecast is null`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { File("/no/such/$it.onnx") }
            forecaster.syncMountedModels(listOf("chronos", "timesfm", "kronos"))
            assertNull(
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0),
                    steps = 4,
                ),
            )
            assertNull(
                forecaster.forecast(
                    modelId = "timesfm",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0),
                    steps = 4,
                ),
            )
        }

    @Test
    fun `given an unmounted model id when forecast is requested then it returns null`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            forecaster.syncMountedModels(emptyList())
            assertNull(
                forecaster.forecast(
                    modelId = "unknown-model",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0),
                    steps = 4,
                ),
            )
        }

    @Test
    fun `given empty closes when forecast is requested then it returns null`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            assertNull(
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(),
                    steps = 4,
                ),
            )
        }

    @Test
    fun `given a non-positive step count when forecast is requested then it does not throw`() =
        runTest {
            val forecaster = OnnxTsfmForecaster { null }
            // Must not throw; result is null either way.
            val result =
                forecaster.forecast(
                    modelId = "chronos",
                    tfmInput = TsfmInput(),
                    closes = doubleArrayOf(1.0, 2.0, 3.0),
                    steps = 0,
                )
            assertNull(result)
        }
}
