package org.daemonlogic.scry.domain.ml.onnx

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.Base64

/**
 * The visible Chronos-3 fallback flag must reflect the covariate ONNX load.
 *
 * A corrupt or missing artifact raises [Chronos3FallbackState]; a later
 * successful load of a valid covariate artifact clears it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Chronos3CovariateLoadFallbackBddSpec {
    @Before
    fun setUp() {
        Chronos3FallbackState.resetForTests()
    }

    @After
    fun tearDown() {
        Chronos3FallbackState.resetForTests()
    }

    @Test
    fun `corrupt covariate artifact sets the visible fallback flag`() =
        runTest {
            val dir = Files.createTempDirectory("chronos3-corrupt").toFile()
            try {
                val corrupt = File(dir, "chronos3-cov-int8.onnx")
                corrupt.writeText("not an onnx model")
                val forecaster = OnnxTsfmForecaster { corrupt }

                forecaster.syncMountedModels(listOf(CHRONOS_ID))

                assertTrue(Chronos3FallbackState.active)
                assertNotNull(Chronos3FallbackState.reason)
                assertTrue(
                    Chronos3FallbackState.reason!!.contains("ONNX load failed"),
                )
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun `unmounted covariate artifact sets the visible fallback flag`() =
        runTest {
            val dir = Files.createTempDirectory("chronos3-missing").toFile()
            try {
                val missing = File(dir, "chronos3-cov-int8.onnx")
                val forecaster = OnnxTsfmForecaster { missing }

                forecaster.syncMountedModels(listOf(CHRONOS_ID))

                assertTrue(Chronos3FallbackState.active)
                assertNotNull(Chronos3FallbackState.reason)
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun `successful covariate load clears the visible fallback flag`() =
        runTest {
            val dir = Files.createTempDirectory("chronos3-load").toFile()
            try {
                val corrupt = File(dir, "corrupt.onnx").apply { writeText("not an onnx model") }
                val valid = File(dir, "chronos3-cov-int8.onnx").apply { writeBytes(COVARIATE_STUB_MODEL) }
                var artifact: File? = corrupt
                val forecaster = OnnxTsfmForecaster { artifact }

                forecaster.syncMountedModels(listOf(CHRONOS_ID))
                assertTrue(Chronos3FallbackState.active)

                artifact = valid
                forecaster.syncMountedModels(listOf(CHRONOS_ID))

                assertFalse(Chronos3FallbackState.active)
                assertNull(Chronos3FallbackState.reason)
            } finally {
                dir.deleteRecursively()
            }
        }

    private companion object {
        const val CHRONOS_ID = "chronos"

        /**
         * Minimal valid ONNX graph with the covariate contract:
         * inputs `context` [1,512], `group_ids` [1], `future_covariates` [1,64]
         * and output `quantile_preds` [1,103,64]. Used only to open a session.
         */
        val COVARIATE_STUB_MODEL: ByteArray =
            Base64.getDecoder().decode(
                "CAkyM01pbmltYWwgY292YXJpYXRlIGNvbnRyYWN0IHN0dWIgZm9yIGxvYWQtcGF0aCB0ZXN0czqoAgpOEgtzaGFwZV9jb25zdCIIQ29uc3RhbnQqNQoFdmFsdWUqKQgDEAdCCW91dF9zaGFwZUoYAQAAAAAAAABnAAAAAAAAAEAAAAAAAAAAoAEECkYKC3NoYXBlX2NvbnN0Eg5xdWFudGlsZV9wcmVkcyIPQ29uc3RhbnRPZlNoYXBlKhYKBXZhbHVlKgoIARABSgQAAAAAoAEEEg5jb3ZhcmlhdGVfc3R1YloaCgdjb250ZXh0Eg8KDQgBEgkKAggBCgMIgARaFwoJZ3JvdXBfaWRzEgoKCAgHEgQKAggBWiMKEWZ1dHVyZV9jb3ZhcmlhdGVzEg4KDAgBEggKAggBCgIIQGIkCg5xdWFudGlsZV9wcmVkcxISChAIARIMCgIIAQoCCGcKAghAQgQKABAS",
            )
    }
}
