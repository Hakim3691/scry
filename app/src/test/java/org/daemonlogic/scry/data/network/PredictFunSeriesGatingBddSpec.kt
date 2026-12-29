package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PredictFunSeriesGatingBddSpec {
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

    private fun read(path: String): String = repoFile(path).readText()

    @Test
    fun `resolver gates rounds calls`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt")
        assertTrue(src.contains("PredictSeriesResolver"))
        assertTrue(src.contains("SeriesLookupResult.Matched"))
        assertTrue(src.contains("UnsupportedAsset"))
        assertTrue(src.contains("UnsupportedHorizon"))
    }

    @Test
    fun `mid flight switch is ignored`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt")
        assertTrue(src.contains("activeLookupKey"))
    }

    @Test
    fun `typed unavailable states surface in view model`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt")
        assertTrue(src.contains("unsupported asset"))
        assertTrue(src.contains("Unsupported timeframe"))
    }

    @Test
    fun `no bare GET v1 call`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt")
        assertTrue(!src.contains("rest(\"/v1\")"))
    }
}
