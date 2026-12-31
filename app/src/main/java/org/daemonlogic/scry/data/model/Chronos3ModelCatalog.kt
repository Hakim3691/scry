package org.daemonlogic.scry.data.model

import java.io.File

/**
 * Pinned metadata for the published Chronos-3 Mini covariate INT8 ONNX release
 * (`Hakim3691/scry`, tag `model-chronos3-mini-cov-v1`).
 *
 * Tensor contract:
 * - `context` [B, 512]
 * - `group_ids` [B]
 * - `future_covariates` [B, 64]
 * - `quantile_preds` [B, 103, 64]
 *
 * The 103 quantile levels come from the `amazon/chronos-3-mini` config
 * (`chronos_config.quantiles`), sorted ascending:
 * 0.001, 0.005, 0.01, 0.02 .. 0.99 in steps of 0.01, 0.995, 0.999.
 */
object Chronos3ModelCatalog {
    const val REPO_ID = "Hakim3691/scry"
    const val RELEASE_TAG = "model-chronos3-mini-cov-v1"
    const val MODEL_ID = "chronos"

    const val ASSET_NAME = "chronos3-mini-c512-h64-cov-int8.onnx"
    const val ASSET_SIZE_BYTES = 54_219_796L
    const val ASSET_SHA256 = "8db2ad7143630f1635880f16ca297d4bfa1cea712d2bd83b4ed18ab69ef0524d"
    const val SHA256SUMS_ASSET = "SHA256SUMS.txt"
    const val MANIFEST_ASSET = "model_manifest.json"
    const val LEGACY_UNIVARIATE_ASSET_NAME = "chronos3-mini-c512-h64-int8.onnx"
    const val UPSTREAM_URL = "https://huggingface.co/amazon/chronos-3-mini"

    const val CONTEXT_LENGTH = 512
    const val HORIZON_LENGTH = 64
    const val QUANTILE_COUNT = 103

    const val INPUT_CONTEXT = "context"
    const val INPUT_GROUP_IDS = "group_ids"
    const val INPUT_FUTURE_COVARIATES = "future_covariates"
    const val OUTPUT_QUANTILE_PREDS = "quantile_preds"

    const val LEVEL_0_1_INDEX = 11
    const val LEVEL_0_5_INDEX = 51
    const val LEVEL_0_9_INDEX = 91

    /** Horizon ids mapped to minutes ahead. */
    val HORIZON_MINUTES: Map<String, Int> = linkedMapOf("1m" to 1, "5m" to 5, "15m" to 15, "30m" to 30, "1h" to 60)

    /** Sorted 103 quantile levels of the covariate head. */
    val QUANTILE_LEVELS: DoubleArray =
        buildList {
            add(0.001)
            add(0.005)
            add(0.01)
            for (percent in 2..99) add(percent / 100.0)
            add(0.995)
            add(0.999)
        }.toDoubleArray()

    /** The 9 levels (0.1 .. 0.9) used by the telemetry CDF and the legacy contract. */
    val STANDARD_LEVELS: DoubleArray = doubleArrayOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9)

    /** Indices of [STANDARD_LEVELS] in [QUANTILE_LEVELS]. */
    val STANDARD_LEVEL_INDICES: IntArray =
        IntArray(STANDARD_LEVELS.size) { index ->
            val level = STANDARD_LEVELS[index]
            val found = QUANTILE_LEVELS.indexOfFirst { kotlin.math.abs(it - level) < 1e-12 }
            require(found >= 0) { "Missing standard quantile level $level" }
            found
        }

    private const val RELEASE_BASE_URL =
        "https://github.com/$REPO_ID/releases/download/$RELEASE_TAG"

    val downloadUrl: String get() = releaseUrl(ASSET_NAME)
    val sha256SumsUrl: String get() = releaseUrl(SHA256SUMS_ASSET)
    val manifestUrl: String get() = releaseUrl(MANIFEST_ASSET)

    fun releaseUrl(asset: String): String = "$RELEASE_BASE_URL/$asset"

    fun artifactSource(): ModelArtifactSource =
        ModelArtifactSource(
            modelId = MODEL_ID,
            displayName = "Chronos-3 Mini",
            microcopy = "Zero-shot covariate forecaster",
            repoId = REPO_ID,
            filePath = ASSET_NAME,
            sizeBytes = ASSET_SIZE_BYTES,
            sha256 = ASSET_SHA256,
            upstreamUrl = UPSTREAM_URL,
            explicitDownloadUrl = downloadUrl,
            baseUrl = "",
        )

    /**
     * Map a horizon in minutes to the 0-based step index of `quantile_preds`.
     * 1m -> 0, 5m -> 4, 15m -> 14, 30m -> 29, 1h -> 59, clamped into 0..63.
     */
    fun horizonIndex(minutes: Int): Int = (minutes - 1).coerceIn(0, HORIZON_LENGTH - 1)

    fun horizonIndex(horizonId: String): Int = horizonIndex(HORIZON_MINUTES[horizonId] ?: 1)

    fun modelsRoot(filesDir: File): File = File(filesDir, "models")

    fun chronosModelDir(filesDir: File): File = File(modelsRoot(filesDir), MODEL_ID)

    fun covariateFile(filesDir: File): File = File(chronosModelDir(filesDir), ASSET_NAME)

    /** Legacy univariate locations that are removed only after the verified switch. */
    fun legacyUnivariateFiles(filesDir: File): List<File> =
        listOf(
            File(chronosModelDir(filesDir), LEGACY_UNIVARIATE_ASSET_NAME),
            File(modelsRoot(filesDir), LEGACY_UNIVARIATE_ASSET_NAME),
        )
}
