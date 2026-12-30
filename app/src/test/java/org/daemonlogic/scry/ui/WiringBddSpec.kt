package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WiringBddSpec {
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
    fun `prediction view model is wired into main activity and prediction screen`() {
        val activity = repoFile("app/src/main/java/org/daemonlogic/scry/MainActivity.kt").readText()
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(activity.contains("PredictionViewModel"))
        assertTrue(activity.contains("predictionViewModel = predictionViewModel"))
        assertTrue(screen.contains("predictionViewModel: PredictionViewModel?"))
        assertTrue(screen.contains("predictionViewModel?.selectCoin"))
        assertTrue(screen.contains("predictionViewModel?.uiState"))
    }

    @Test
    fun `coin dropdown is wired into prediction screen`() {
        val start = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        val prediction = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(start.contains("CoinDropdown("))
        assertTrue(prediction.contains("CoinDropdown("))
    }

    @Test
    fun `klines cache and chronos engine are wired into data and inference paths`() {
        val repository = repoFile("app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt").readText()
        val forecaster = repoFile("app/src/main/java/org/daemonlogic/scry/domain/ml/onnx/TsfmForecaster.kt").readText()
        assertTrue(repository.contains("KlinesCache(database.candleDao())"))
        assertTrue(repository.contains("OnnxTsfmForecaster()"))
        assertTrue(forecaster.contains("OnnxChronosEngine()"))
        assertTrue(repository.contains("klinesCache.getKlines("))
        assertTrue(repository.contains("klinesCache.putKlines("))
        assertTrue(repository.contains("tsfmForecaster"))
        assertTrue(repository.contains(".forecast("))
        assertTrue(forecaster.contains("chronosEngine.forecast("))
    }
}
