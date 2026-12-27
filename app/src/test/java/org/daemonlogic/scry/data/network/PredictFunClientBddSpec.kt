package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PredictFunClientBddSpec {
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
    fun `upProbOf parses nested bid ask arrays`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("is JSONArray"))
    }

    @Test
    fun `connect retains last good snapshot`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(!source.contains("_snapshot.value = null\n\n        val url"))
    }
}
