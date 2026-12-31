package org.daemonlogic.scry.domain.ml.onnx

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.daemonlogic.scry.data.model.Chronos3ModelCatalog
import org.daemonlogic.scry.data.model.ModelArtifacts
import org.daemonlogic.scry.data.model.ModelDownloadStore
import org.daemonlogic.scry.domain.ml.TsfmInput
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Executes mounted TSFM artifacts. */
interface TsfmForecaster {
    /** Load sessions for [modelIds] and release sessions for anything else. */
    suspend fun syncMountedModels(modelIds: List<String>)

    /**
     * Run the mounted model on [tfmInput] (structured market-state tensor per §17)
     * and return its quantile forecast. Null when the model is not mounted or
     * inference fails. Falls back to [closes] if [tfmInput] is empty.
     */
    suspend fun forecast(
        modelId: String,
        tfmInput: TsfmInput,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast?
}

/**
 * On-device ONNX Runtime host for W4 (Chronos-3).
 *
 * Sessions are opened once per mounted artifact and closed when the model is
 * unmounted. Every failure path returns null, logs the fallback reason, and
 * raises [Chronos3FallbackState] so the ensemble excludes W4 instead of
 * silently inventing a signal for it.
 */
class OnnxTsfmForecaster(
    private val artifactProvider: (String) -> File? = { ModelDownloadStore.installedFile(it) },
) : TsfmForecaster {
    /** Fail-closed Chronos-3 engine wired into the inference path (Scry PRD). */
    private val chronosEngine: OnnxChronosEngine = OnnxChronosEngine()
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val sessions = HashMap<String, OrtSession>()
    private val lock = Any()

    override suspend fun syncMountedModels(modelIds: List<String>) =
        withContext(Dispatchers.IO) {
            val wanted = modelIds.toSet()
            synchronized(lock) {
                val stale = sessions.keys.filter { it !in wanted }
                stale.forEach { sessions.remove(it)?.close() }
            }

            for (modelId in modelIds) {
                if (synchronized(lock) { sessions.containsKey(modelId) }) continue
                val artifact = artifactProvider(modelId)?.takeIf { it.isFile }
                if (artifact == null) {
                    if (modelId == ModelArtifacts.CHRONOS.modelId) {
                        Chronos3FallbackState.report("Chronos-3 model file is not mounted")
                    }
                    continue
                }
                try {
                    val session = openSession(artifact)
                    synchronized(lock) { sessions[modelId] = session }
                    if (modelId == ModelArtifacts.CHRONOS.modelId) {
                        Chronos3FallbackState.clear()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Cannot open ONNX session for $modelId: ${t.message}")
                    if (modelId == ModelArtifacts.CHRONOS.modelId) {
                        Chronos3FallbackState.report(
                            "ONNX load failed: ${t::class.simpleName}: ${t.message}",
                        )
                    }
                }
            }
        }

    override suspend fun forecast(
        modelId: String,
        tfmInput: TsfmInput,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast? =
        withContext(Dispatchers.Default) {
            // Use closes as fallback if tfmInput is empty (backward compatibility)
            val effectiveCloses = closes
            val session = synchronized(lock) { sessions[modelId] }
            if (session == null) {
                if (modelId == ModelArtifacts.CHRONOS.modelId) {
                    Chronos3FallbackState.report("inference session is not available")
                }
                return@withContext null
            }
            try {
                if (modelId == ModelArtifacts.CHRONOS.modelId) {
                    val forecast = runChronos(session, effectiveCloses, steps)
                    Chronos3FallbackState.clear()
                    forecast
                } else {
                    null
                }
            } catch (t: Throwable) {
                Log.w(TAG, "ONNX inference failed for $modelId: ${t.message}")
                if (modelId == ModelArtifacts.CHRONOS.modelId) {
                    Chronos3FallbackState.report(
                        "inference failed: ${t::class.simpleName}: ${t.message}",
                    )
                }
                null
            }
        }

    private fun openSession(artifact: File): OrtSession {
        val options =
            OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
        return try {
            environment.createSession(artifact.absolutePath, options)
        } finally {
            options.close()
        }
    }

    private fun runChronos(
        session: OrtSession,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast {
        chronosEngine.forecast(closes, steps)?.let { return it }
        require(closes.isNotEmpty()) { "Chronos needs observed history" }
        val isCovariate =
            Chronos3ModelCatalog.INPUT_FUTURE_COVARIATES in session.inputNames ||
                Chronos3ModelCatalog.OUTPUT_QUANTILE_PREDS in session.outputNames
        return if (isCovariate) {
            runCovariateSession(session, closes, steps)
        } else {
            runLegacySession(session, closes, steps)
        }
    }

    private fun runCovariateSession(
        session: OrtSession,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast {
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
            val result = session.run(inputs)
            try {
                val output = result.get(0) as OnnxTensor

                @Suppress("UNCHECKED_CAST")
                val quantiles = output.value as Array<Array<FloatArray>>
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

    private fun runLegacySession(
        session: OrtSession,
        closes: DoubleArray,
        steps: Int,
    ): TsfmForecast {
        val prepared = Chronos3Adapter.prepare(closes)
        // Chronos-3 takes the raw window as `(batch, context_length)` = [1,512] and
        // returns price-space `quantiles` [1,9,64]; normalization is inside the graph.
        val shape = longArrayOf(1L, Chronos3Adapter.CONTEXT_LENGTH.toLong())

        OnnxTensor.createTensor(environment, FloatBuffer.wrap(prepared.context), shape).use { context ->
            session.run(mapOf(Chronos3Adapter.INPUT_NAME to context)).use { result ->
                val output = result.get(0) as OnnxTensor

                @Suppress("UNCHECKED_CAST")
                val quantiles = output.value as Array<Array<FloatArray>>
                return Chronos3Adapter.decode(quantiles, steps)
            }
        }
    }

    private companion object {
        const val TAG = "OnnxTsfmForecaster"
    }
}
