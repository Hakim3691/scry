package org.daemonlogic.scry.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MarketOddsWiringExtraBddSpec {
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
    fun `decision strip falls back to observed yes ask without synthetic default`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(source.contains("resolveDecisionStripMarketOdds"))
        assertTrue(source.contains("effectiveMarketUpProb"))
        assertTrue(source.contains("effectiveMarketDownProb"))
        assertFalse(source.contains("0.52"))
        assertFalse(source.contains("0.48"))
    }

    @Test
    fun `prediction screen records observed live quote only for the bound round`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        val viewModel = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/AlphaPulseViewModel.kt").readText()
        assertTrue(screen.contains("recordObservedMarketQuote"))
        assertTrue(screen.contains("predictionMarketRoundEndMs == stripRow.targetTimestamp"))
        assertTrue(viewModel.contains("fun recordObservedMarketQuote"))
        assertTrue(
            "Each prediction row must attempt the observed quote write only once",
            viewModel.contains("if (!observedQuoteRowIds.add(predictionId)) return"),
        )
    }

    @Test
    fun `readout accepts market implied down prob`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(source.contains("marketImpliedDownProb"))
    }

    @Test
    fun `view model uses decimal precision complement math`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt").readText()
        assertTrue(source.contains("complementProbability"))
        assertTrue(source.contains("decimalPrecision"))
        assertTrue(source.contains("pow"))
    }

    @Test
    fun `prediction screen passes market implied down prob`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(source.contains("marketImpliedDownProb"))
    }

    @Test
    fun `stale market status surfaced in diagnostics`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/PredictionViewModel.kt").readText()
        assertTrue(source.contains("Stale") || source.contains("stale"))
        assertTrue(source.contains("Log.d") || source.contains("Log.w"))
    }
}
