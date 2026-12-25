package org.daemonlogic.scry.domain.ml.onnx

/**
 * Optional covariate / text-steering hooks for Chronos-3 (BedrockTranslator /
 * Qwen3-Embedding-0.6B equivalent). Disabled by default on-device; callers must
 * explicitly opt in.
 *
 * Spec Ref: Scry PRD Feature 4 (Full Chronos-3 Capability Boundary).
 */
interface ChronosCovariateHook {
    /** Whether this hook is enabled. Defaults to false (opt-in). */
    val enabled: Boolean get() = false

    /** Transform the prepared context before inference. No-op by default. */
    fun steer(context: FloatArray): FloatArray = context
}
