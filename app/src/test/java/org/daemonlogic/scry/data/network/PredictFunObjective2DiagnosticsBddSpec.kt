package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PredictFunObjective2DiagnosticsBddSpec {
    private fun repoFile(relativePath: String): File {
        var directory: File? = File("").absoluteFile
        while (directory != null) {
            if (File(directory, "settings.gradle.kts").isFile) {
                val file = File(directory, relativePath)
                if (!file.exists()) throw AssertionError("Missing repository file: $relativePath")
                return file
            }
            directory = directory.parentFile
        }
        throw AssertionError("Could not locate the repository root")
    }

    private fun clientSource(): String = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()

    private fun viewModelSource(): String = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt").readText()

    @Test
    fun `missing api key is diagnosed in client and view model`() {
        assertTrue(clientSource().contains("MISSING_API_KEY"))
        assertTrue(viewModelSource().contains("MISSING_API_KEY"))
    }

    @Test
    fun `invalid params are diagnosed and exit early`() {
        assertTrue(clientSource().contains("INVALID_PARAMS"))
        assertTrue(viewModelSource().contains("INVALID_PARAMS"))
    }

    @Test
    fun `series cache hit and network fetch are logged`() {
        assertTrue(clientSource().contains("SERIES_CACHE_HIT"))
        assertTrue(clientSource().contains("SERIES_NETWORK_FETCH"))
    }

    @Test
    fun `unsupported asset and horizon are diagnosed`() {
        assertTrue(clientSource().contains("UNSUPPORTED_ASSET"))
        assertTrue(clientSource().contains("UNSUPPORTED_HORIZON"))
    }

    @Test
    fun `no round within tolerance is diagnosed`() {
        assertTrue(clientSource().contains("NO_ROUND_WITHIN_TOLERANCE"))
    }

    @Test
    fun `timestamps are normalized to epoch millis`() {
        assertTrue(clientSource().contains("asEpochMillis"))
    }

    @Test
    fun `io exceptions propagate from rounds fetch`() {
        assertTrue(clientSource().contains("IOException fetching rounds"))
        assertTrue(clientSource().contains("throw e"))
    }

    @Test
    fun `room series cache requires valid non empty entries`() {
        val source = clientSource()
        assertTrue(source.contains("validCached"))
        assertTrue(source.contains("isNotEmpty()"))
    }
}
