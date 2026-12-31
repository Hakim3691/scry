package org.daemonlogic.scry.domain.ml.onnx

import java.util.logging.Logger

/**
 * Explicit, visible fallback state for the Chronos-3 ONNX path.
 *
 * Set whenever loading the graph or running inference fails. The repository
 * mirrors it into the W4 model health row so the degradation is visible and
 * logged instead of silently producing a zero W4 contribution.
 */
object Chronos3FallbackState {
    private val logger: Logger = Logger.getLogger("Chronos3Onnx")

    @Volatile
    var active: Boolean = false
        private set

    @Volatile
    var reason: String? = null
        private set

    @Synchronized
    fun report(reason: String) {
        active = true
        this.reason = reason
        logger.warning("CHRONOS3_FALLBACK active=true reason=$reason")
    }

    @Synchronized
    fun clear() {
        active = false
        reason = null
    }

    @Synchronized
    fun resetForTests() {
        active = false
        reason = null
    }
}
