package org.daemonlogic.scry.domain.ml.onnx

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.daemonlogic.scry.data.model.Chronos3ModelCatalog
import org.daemonlogic.scry.data.model.ModelDownloadStore
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * On-device ONNX engine for the pinned Chronos-3 Mini artifacts.
 *
 * Supports both graph contracts:
 * - covariate graph: `context` [B,512], `group_ids` [B], `future_covariates` [B,64]
 *   -> `quantile_preds` [B,103,64];
 * - legacy univariate graph: `context` [1,512] -> `quantiles` [1,9,64].
 *
 * Unknown future covariates are always NaN-filled; no realized future price is
 * ever passed to the graph. Fail-closed: errors return null, log a visible
 * fallback flag, and never fabricate a forecast.
 *
 * Spec Ref: Scry PRD - OnnxChronosEngine.
 */
open class OnnxChronosEngine(
    private val modelFile: File? = null,
) {
    constructor(modelPath: String?) : this(modelPath?.let { File(it) })

    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var session: OrtSession? = null

    /** True only when a Chronos artifact is available on disk. */
    fun isAvailable(): Boolean {
        val file = resolveFile()
        return file != null && file.isFile && file.length() > 0L
    }

    /** Absolute path of the resolved Chronos artifact, or null. */
    fun modelPath(): String? = resolveFile()?.absolutePath

    /**
     * True only when the covariate graph opens an ONNX session and exposes the
     * expected covariate inputs and `quantile_preds` output.
     */
    fun canInitializeSession(file: File? = resolveFile()): Boolean =
        runCatching {
            val candidate = file ?: return false
            if (!candidate.isFile) return false
            val opened = openSession(candidate) ?: return false
            try {
                Chronos3ModelCatalog.INPUT_CONTEXT in opened.inputNames &&
                    Chronos3ModelCatalog.INPUT_FUTURE_COVARIATES in opened.inputNames &&
                    Chronos3ModelCatalog.OUTPUT_QUANTILE_PREDS in opened.outputNames
            } finally {
                runCatching { opened.close() }
            }
        }.getOrDefault(false)

    /**
     * Run Chronos inference for [steps] steps from [closes].
     * Returns null on any failure (missing file, bad tensor, exception).
     */
    fun forecast(
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? =
        runCatching { runInternal(closes, steps) }.getOrElse { error ->
            Chronos3FallbackState.report(
                "Chronos-3 ONNX inference failed: ${error.message ?: error::class.simpleName}",
            )
            null
        }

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
        val isCovariate =
            Chronos3ModelCatalog.INPUT_FUTURE_COVARIATES in sess.inputNames ||
                Chronos3ModelCatalog.INPUT_GROUP_IDS in sess.inputNames
        return if (isCovariate) {
            runCovariate(sess, closes, steps)
        } else {
            runLegacy(sess, closes, steps)
        }
    }

    private fun runCovariate(
        sess: OrtSession,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? {
        val prepared = Chronos3CovariateAdapter.prepare(closes)
        val contextShape = longArrayOf(1L, Chronos3CovariateAdapter.CONTEXT_LENGTH.toLong())
        val groupShape = longArrayOf(1L)
        val covariateShape = longArrayOf(1L, Chronos3CovariateAdapter.HORIZON_LENGTH.toLong())
        val context =
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(prepared.context), contextShape)
        val groupIds =
            OnnxTensor.createTensor(environment, LongBuffer.wrap(prepared.groupIds), groupShape)
        val covariates =
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(prepared.futureCovariates),
                covariateShape,
            )
        try {
            val inputs =
                mapOf(
                    Chronos3ModelCatalog.INPUT_CONTEXT to context,
                    Chronos3ModelCatalog.INPUT_GROUP_IDS to groupIds,
                    Chronos3ModelCatalog.INPUT_FUTURE_COVARIATES to covariates,
                )
            val result = sess.run(inputs)
            try {
                val output = result.get(0) as? OnnxTensor ?: return null

                @Suppress("UNCHECKED_CAST")
                val quantiles = output.value as? Array<Array<FloatArray>> ?: return null
                return Chronos3CovariateAdapter.decode(quantiles, steps)
            } finally {
                result.close()
            }
        } finally {
            context.close()
            groupIds.close()
            covariates.close()
        }
    }

    private fun runLegacy(
        sess: OrtSession,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? {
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
        return runCatching { ModelDownloadStore.activeChronosFile() }.getOrNull()
    }

    fun close() {
        runCatching { session?.close() }
        session = null
    }
}
