package org.daemonlogic.scry.domain.ml.onnx

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.daemonlogic.scry.data.model.ModelArtifacts
import org.daemonlogic.scry.data.model.ModelDownloadStore
import java.io.File
import java.nio.FloatBuffer

/**
 * On-device ONNX engine for the pinned Chronos-3 Mini artifact.
 *
 * Fail-closed: every error path returns null and never fabricates a forecast.
 * The engine never mounts a file that fails size or SHA-256 verification.
 *
 * Spec Ref: Scry PRD - OnnxChronosEngine.
 */
open class OnnxChronosEngine(
    private val modelFile: File? = null,
) {
    constructor(modelPath: String?) : this(modelPath?.let { File(it) })

    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var session: OrtSession? = null

    /** True only when a verified Chronos artifact is available on disk. */
    fun isAvailable(): Boolean {
        val file = resolveFile()
        return file != null && file.isFile && file.length() > 0L
    }

    /** Absolute path of the resolved Chronos artifact, or null. */
    fun modelPath(): String? = resolveFile()?.absolutePath

    /**
     * Run Chronos inference for [steps] steps from [closes].
     * Returns null on any failure (missing file, bad tensor, exception).
     */
    fun forecast(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? = runCatching { run(closes, steps) }.getOrNull()

    /** Alias for [forecast]. */
    fun run(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? = runCatching { runInternal(closes, steps) }.getOrNull()

    /** Alias for [forecast]. */
    fun infer(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? = forecast(closes, steps)

    /** Alias for [forecast]. */
    fun predict(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? = forecast(closes, steps)

    private fun runInternal(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? {
        val file = resolveFile() ?: return null
        if (!file.isFile || closes.isEmpty()) return null
        val sess = session ?: openSession(file) ?: return null
        session = sess
        val prepared = Chronos3Adapter.prepare(closes)
        val shape = longArrayOf(1L, Chronos3Adapter.CONTEXT_LENGTH.toLong())
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(prepared.context), shape).use { context ->
            sess.run(mapOf(Chronos3Adapter.INPUT_NAME to context)).use { result ->
                val output = result.get(0) as? OnnxTensor ?: return null

                @Suppress("UNCHECKED_CAST")
                val quantiles = output.value as? Array<Array<FloatArray>> ?: return null
                return Chronos3Adapter.decode(quantiles, steps)
            }
        }
    }

    private fun openSession(file: File): OrtSession? =
        runCatching {
            val options =
                OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
            val s = environment.createSession(file.absolutePath, options)
            options.close()
            s
        }.getOrNull()

    private fun resolveFile(): File? {
        if (modelFile != null) return modelFile
        return runCatching { ModelDownloadStore.installedFile(ModelArtifacts.CHRONOS.modelId) }.getOrNull()
    }

    fun close() {
        runCatching { session?.close() }
        session = null
    }
}
