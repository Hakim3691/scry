package org.daemonlogic.scry.data.model

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Streams a pinned model asset to `filesDir/models/...`.
 *
 * - Bytes go to `<target>.part` while SHA-256 is computed.
 * - Size and SHA-256 must match before the file can replace the target.
 * - When [sidecarUrl] is supplied and fetched, `SHA256SUMS.txt` is cross-checked.
 * - The `.part` file is deleted on HTTP, IO, size, or hash failure.
 * - The existing target is never deleted before the verified rename succeeds.
 */
class ModelAssetDownloader(
    private val client: OkHttpClient = OkHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun download(
        source: ModelArtifactSource,
        target: File,
        expectedSha256: String = source.sha256,
        sidecarUrl: String? = null,
        onProgress: (Float) -> Unit = {},
    ): File =
        withContext(ioDispatcher) {
            val parent =
                target.parentFile
                    ?: throw IOException("No parent directory for ${target.path}")
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Cannot create model directory ${parent.path}")
            }

            val freeSpace = parent.usableSpace
            if (freeSpace > 0 && freeSpace < source.sizeBytes) {
                throw IOException(
                    "Not enough free storage: need ${source.sizeMb} MB, " +
                        "have ${freeSpace / (1024L * 1024L)} MB",
                )
            }

            val partial = File(parent, "${target.name}.part")
            partial.delete()
            onProgress(0f)

            try {
                val actualSha256 =
                    streamToPartial(source, partial, expectedSha256, onProgress)
                if (sidecarUrl != null) {
                    val sidecarSha = fetchSidecarDigest(sidecarUrl, target.name)
                    if (sidecarSha != null && !sidecarSha.equals(actualSha256, ignoreCase = true)) {
                        throw IOException(
                            "SHA256SUMS.txt mismatch for ${target.name}: " +
                                "expected $expectedSha256, found $sidecarSha",
                        )
                    }
                }

                // Atomic replacement: the old target stays intact until the verified
                // `.part` file is moved into place.
                if (!partial.renameTo(target)) {
                    val moved =
                        runCatching {
                            java.nio.file.Files.move(
                                partial.toPath(),
                                target.toPath(),
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            )
                        }.isSuccess
                    if (!moved) {
                        throw IOException("Cannot mount ${source.displayName} at ${target.path}")
                    }
                }
                onProgress(1f)
                target
            } catch (t: Throwable) {
                partial.delete()
                throw t
            }
        }

    private suspend fun streamToPartial(
        source: ModelArtifactSource,
        partial: File,
        expectedSha256: String,
        onProgress: (Float) -> Unit,
    ): String {
        val request = Request.Builder().url(source.downloadUrl).build()
        var actualSha256 = ""
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Artifact download failed with HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Artifact response had no body")
            val expectedBytes = source.sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            var lastPercent = -1

            body.byteStream().use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        written += read
                        val percent =
                            if (expectedBytes > 0) {
                                (written * 100L / expectedBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent / 100f)
                        }
                    }
                }
            }

            if (written != expectedBytes) {
                throw IOException(
                    "Artifact size mismatch: expected $expectedBytes bytes, received $written",
                )
            }

            actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                throw IOException("Artifact checksum mismatch for ${source.displayName}")
            }
            if (!actualSha256.equals(source.sha256, ignoreCase = true)) {
                throw IOException("Artifact checksum mismatch for ${source.displayName}")
            }
        }
        return actualSha256
    }

    /**
     * Read the digest for [fileName] from a fetched `SHA256SUMS.txt`.
     * Returns null when the sidecar is unavailable or blank; throws when the
     * sidecar is present but does not list the asset.
     */
    private fun fetchSidecarDigest(
        sidecarUrl: String,
        fileName: String,
    ): String? {
        val request = Request.Builder().url(sidecarUrl).build()
        val response = runCatching { client.newCall(request).execute() }.getOrNull() ?: return null
        response.use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            for (line in body.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                val parts = trimmed.split(Regex("\\s+"), limit = 2)
                if (parts.size != 2) continue
                val listedName = parts[1].trim().removePrefix("*")
                if (listedName == fileName || listedName.endsWith("/$fileName")) {
                    return parts[0].trim()
                }
            }
            throw IOException("SHA256SUMS.txt has no entry for $fileName")
        }
    }
}
