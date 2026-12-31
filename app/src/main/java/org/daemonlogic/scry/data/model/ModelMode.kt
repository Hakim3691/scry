package org.daemonlogic.scry.data.model

import android.content.Context
import java.io.File

/** Which Chronos-3 graph the inference path should execute. */
enum class ModelMode {
    UNIVARIATE,
    COVARIATE,
}

/**
 * Owns the active Chronos-3 [ModelMode].
 *
 * The default changes from [ModelMode.UNIVARIATE] to [ModelMode.COVARIATE] only
 * after two gates pass:
 * 1. the covariate file matches the pinned size and SHA-256;
 * 2. the ONNX runtime opened a session for it successfully.
 *
 * The legacy univariate file is deleted only after that switch succeeds.
 */
object ModelModeStore {
    private const val PREFS_NAME = "scry_model_mode"
    private const val KEY_ACTIVE_MODE = "active_mode"
    private const val KEY_COVARIATE_VERIFIED = "covariate_verified"

    fun activeMode(context: Context): ModelMode {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val activeName = prefs.getString(KEY_ACTIVE_MODE, null)
        return if (activeName == ModelMode.COVARIATE.name && prefs.getBoolean(KEY_COVARIATE_VERIFIED, false)) {
            ModelMode.COVARIATE
        } else {
            ModelMode.UNIVARIATE
        }
    }

    fun isCovariateVerified(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_COVARIATE_VERIFIED, false)

    fun isCovariateActive(context: Context): Boolean = activeMode(context) == ModelMode.COVARIATE

    /**
     * Try to switch the active default to [ModelMode.COVARIATE].
     *
     * @param covariateFile the downloaded covariate artifact
     * @param sessionInitialized true only when an ONNX session opened for [covariateFile]
     * @param source expected size and digest; production uses the published catalog
     * @return true when the mode switched and legacy files were removed
     */
    fun activateCovariateAfterVerification(
        context: Context,
        covariateFile: File,
        sessionInitialized: Boolean,
        source: ModelArtifactSource = Chronos3ModelCatalog.artifactSource(),
    ): Boolean {
        if (!sessionInitialized) return false
        if (!ModelArtifactsVerifier.matches(source, covariateFile)) return false

        val app = context.applicationContext
        val committed =
            app
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACTIVE_MODE, ModelMode.COVARIATE.name)
                .putBoolean(KEY_COVARIATE_VERIFIED, true)
                .commit()
        if (!committed) return false

        Chronos3ModelCatalog
            .legacyUnivariateFiles(app.filesDir)
            .forEach { legacy -> if (legacy.exists()) legacy.delete() }
        return true
    }

    /** Test seam: restore the initial unrepresented state. */
    fun reset(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }
}
