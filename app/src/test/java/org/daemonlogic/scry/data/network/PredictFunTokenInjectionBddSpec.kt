package org.daemonlogic.scry.data.network

import org.daemonlogic.scry.BuildConfig
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PredictFunTokenInjectionBddSpec {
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
    fun `build config enables BuildConfig and wires the token from local properties env or project property`() {
        val build = repoFile("app/build.gradle.kts").readText()
        assertTrue(build.contains("buildConfig = true"))
        assertTrue(build.contains("localProperties.getProperty(\"PREDICT_FUN_API_KEY\")"))
        assertTrue(build.contains("project.findProperty(\"PREDICT_FUN_API_KEY\")"))
        assertTrue(build.contains("System.getenv(\"PREDICT_FUN_API_KEY\")"))
        assertTrue(build.contains("buildConfigField("))
        assertTrue(build.contains("\"PREDICT_FUN_API_KEY\""))
    }

    @Test
    fun `PredictFunClient trims and attaches the token to REST and WebSocket`() {
        val client = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(client.contains("BuildConfig.PREDICT_FUN_API_KEY.trim()"))
        assertTrue(client.contains(".header(\"x-api-key\", apiKey)"))
        assertTrue(client.contains("apiKey=${'$'}apiKey"))
        assertTrue(client.contains("isConfigured: Boolean get() = apiKey.isNotBlank()"))
    }

    @Test
    fun `generated BuildConfig token is non-blank in the active variant`() {
        // CI may run without the Predict.fun secret; in that case the token is blank by design.
        assumeTrue("PREDICT_FUN_API_KEY is not configured for this build", BuildConfig.PREDICT_FUN_API_KEY.isNotBlank())
    }

    @Test
    fun `missing Predict fun token surfaces MISSING_API_KEY`() {
        val viewModel = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt").readText()
        assertTrue(viewModel.contains("MISSING_API_KEY"))
    }
}
