package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HistoricalMarketFreezeBddSpec {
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
    fun `readout freezes market odds in historical lock`() {
        val readout = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        val mapper = repoFile("app/src/main/java/org/daemonlogic/scry/ui/model/SnapshotPillUiState.kt").readText()
        assertTrue(readout.contains("isHistoricalLocked"))
        assertTrue(readout.contains("settlementSnapshot"))
        assertTrue(mapper.contains("effectiveMarketUpProb"))
        assertTrue(mapper.contains("-- / --"))
    }

    @Test
    fun `prediction screen passes lock and snapshot to readout`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("isHistoricalLocked = isHistoricalLocked"))
        assertTrue(screen.contains("settlementSnapshot = settlementSnapshot"))
        assertTrue(screen.contains("if (isHistoricalLocked) null"))
    }
}
