package org.daemonlogic.scry.data.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Behaviour of the covariate asset downloader and the verified mode switch.
 *
 * Covers the required safety properties:
 * - hash mismatch deletes the `.part` file and keeps the existing model untouched;
 * - a verified `.part` file atomically replaces the target;
 * - the legacy univariate file is deleted only after both SHA-256 verification
 *   and successful ONNX session initialization.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Chronos3ModelDownloadBddSpec {
    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var downloader: ModelAssetDownloader

    private val payload = ByteArray(120_000) { (it % 251).toByte() }
    private val oldBytes = ByteArray(64) { 0x11 }
    private val assetName = Chronos3ModelCatalog.ASSET_NAME

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()
        downloader = ModelAssetDownloader(OkHttpClient())
        ModelModeStore.reset(context)
        File(context.filesDir, "models").deleteRecursively()
    }

    @After
    fun tearDown() {
        server.shutdown()
        ModelModeStore.reset(context)
        File(context.filesDir, "models").deleteRecursively()
    }

    @Test
    fun `given a hash mismatch when downloaded then part is deleted and existing active model stays`() =
        runTest {
            val target = File(context.filesDir, "models/chronos/$assetName")
            target.parentFile!!.mkdirs()
            target.writeBytes(oldBytes)
            val partial = File(target.parentFile, "$assetName.part")
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
            val source = source(sha256 = sha256Of("wrong-release".toByteArray()))

            try {
                downloader.download(source, target)
                throw AssertionError("Expected a checksum failure")
            } catch (expected: IOException) {
                assertTrue(expected.message!!.contains("checksum", ignoreCase = true))
            }

            assertFalse("The .part file must be deleted", partial.exists())
            assertTrue("The existing active model must stay untouched", target.isFile)
            assertArrayEquals(oldBytes, target.readBytes())
        }

    @Test
    fun `given a verified download when installed then part atomically replaces the target`() =
        runTest {
            val target = File(context.filesDir, "models/chronos/$assetName")
            target.parentFile!!.mkdirs()
            target.writeBytes(oldBytes)
            val partial = File(target.parentFile, "$assetName.part")
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
            val source = source()

            val installed = downloader.download(source, target)

            assertEquals(target, installed)
            assertArrayEquals(payload, target.readBytes())
            assertFalse("The .part file must be gone after the atomic move", partial.exists())
        }

    @Test
    fun `given a sidecar digest mismatch when downloaded then part is deleted and target stays`() =
        runTest {
            val target = File(context.filesDir, "models/chronos/$assetName")
            target.parentFile!!.mkdirs()
            target.writeBytes(oldBytes)
            val partial = File(target.parentFile, "$assetName.part")
            val source = source()
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write("${sha256Of("other".toByteArray())}  $assetName\n".toByteArray())),
            )

            try {
                downloader.download(
                    source = source,
                    target = target,
                    sidecarUrl = server.url("/SHA256SUMS.txt").toString(),
                )
                throw AssertionError("Expected a sidecar checksum failure")
            } catch (expected: IOException) {
                assertTrue(expected.message!!.contains("SHA256SUMS.txt mismatch"))
            }

            assertFalse(partial.exists())
            assertArrayEquals(oldBytes, target.readBytes())
        }

    @Test
    fun `given verified covariate but failed session init then mode does not switch and legacy stays`() {
        val covariate = writeCovariateFile()
        val legacy = writeLegacyFiles()

        val switched =
            ModelModeStore.activateCovariateAfterVerification(
                context = context,
                covariateFile = covariate,
                sessionInitialized = false,
                source = source(),
            )

        assertFalse(switched)
        assertEquals(ModelMode.UNIVARIATE, ModelModeStore.activeMode(context))
        assertTrue(legacy.all { it.isFile })
    }

    @Test
    fun `given wrong hash but successful session init then mode does not switch and legacy stays`() {
        val covariate = writeCovariateFile(ByteArray(payload.size) { 0x7F })
        val legacy = writeLegacyFiles()

        val switched =
            ModelModeStore.activateCovariateAfterVerification(
                context = context,
                covariateFile = covariate,
                sessionInitialized = true,
                source = source(),
            )

        assertFalse(switched)
        assertEquals(ModelMode.UNIVARIATE, ModelModeStore.activeMode(context))
        assertTrue(legacy.all { it.isFile })
    }

    @Test
    fun `given verified covariate and successful session init then mode switches and legacy is deleted`() {
        val covariate = writeCovariateFile()
        val legacy = writeLegacyFiles()
        assertTrue(legacy.all { it.isFile })

        val switched =
            ModelModeStore.activateCovariateAfterVerification(
                context = context,
                covariateFile = covariate,
                sessionInitialized = true,
                source = source(),
            )

        assertTrue(switched)
        assertEquals(ModelMode.COVARIATE, ModelModeStore.activeMode(context))
        assertTrue(ModelModeStore.isCovariateVerified(context))
        assertTrue(legacy.none { it.exists() })
    }

    private fun writeCovariateFile(bytes: ByteArray = payload): File =
        File(context.filesDir, "models/chronos/$assetName").also { file ->
            file.parentFile!!.mkdirs()
            file.writeBytes(bytes)
        }

    private fun writeLegacyFiles(): List<File> {
        val files = Chronos3ModelCatalog.legacyUnivariateFiles(context.filesDir)
        files.forEach { file ->
            file.parentFile!!.mkdirs()
            file.writeBytes(oldBytes)
        }
        return files
    }

    private fun source(sha256: String = sha256Of(payload)) =
        ModelArtifactSource(
            modelId = "chronos",
            displayName = "Chronos-3 Covariate Test",
            microcopy = "test",
            repoId = "test/chronos-cov",
            filePath = assetName,
            sizeBytes = payload.size.toLong(),
            sha256 = sha256,
            baseUrl = server.url("/").toString().trimEnd('/'),
        )

    private fun sha256Of(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun assertArrayEquals(
        expected: ByteArray,
        actual: ByteArray,
    ) {
        assertTrue("downloaded bytes differ", expected.contentEquals(actual))
    }
}
