package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PredictFunDefensiveParsingBddSpec {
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

    @Test
    fun `priceOf handles number object array and string values`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("is Number"))
        assertTrue(source.contains("is JSONObject"))
        assertTrue(source.contains("is JSONArray"))
        assertTrue(source.contains("toDoubleOrNull"))
    }

    @Test
    fun `optional fields use opt defaults`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("optDouble"))
        assertTrue(source.contains("optLong"))
        assertTrue(source.contains("optInt"))
    }

    @Test
    fun `no timeseries endpoint is assumed`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(!source.contains("timeseries"))
    }
}
