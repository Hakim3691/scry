package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StaleOracleBasisWiringBddSpec {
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
    fun `chart header marks stale oracle basis`() {
        val chart = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SpotPredictionOverlayChart.kt").readText()
        assertTrue(chart.contains("isBasisStale"))
        assertTrue(chart.contains("stale"))
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("chartIsBasisStale"))
        assertTrue(screen.contains("isBasisStale = chartIsBasisStale"))
    }

    @Test
    fun `crosshair readout marks stale oracle basis`() {
        val readout = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("isBasisStale"))
        assertTrue(readout.contains("stale"))
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("SelectedPointReadout("))
        assertTrue(screen.contains("isBasisStale = selectedAligned?.isBasisStale"))
    }
}
