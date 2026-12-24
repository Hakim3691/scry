package org.daemonlogic.scry.data.model

import android.content.Context

/**
 * Manages the lifecycle of mountable model artifacts: download, verify, and mount.
 *
 * It is a thin facade over [ModelDownloadStore], so the store remains the single
 * source of truth for mount state while callers can depend on a manager type.
 *
 * Spec Ref: §47 Model Download Architecture.
 */
class ModelDownloadManager(
    private val context: Context? = null,
) {
    init {
        context?.let { ModelDownloadStore.init(it) }
    }

    fun stateOf(modelId: String): ModelDownloadState = ModelDownloadStore.stateOf(modelId)

    fun isReady(modelId: String): Boolean = ModelDownloadStore.isReady(modelId)

    suspend fun download(modelId: String) = ModelDownloadStore.download(modelId)

    fun readyModelIds(): List<String> = ModelDownloadStore.readyModelIds()

    companion object {
        fun init(context: Context) = ModelDownloadStore.init(context)

        fun stateOf(modelId: String): ModelDownloadState = ModelDownloadStore.stateOf(modelId)

        fun isReady(modelId: String): Boolean = ModelDownloadStore.isReady(modelId)

        suspend fun download(modelId: String) = ModelDownloadStore.download(modelId)

        fun readyModelIds(): List<String> = ModelDownloadStore.readyModelIds()
    }
}
