package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlignmentWiringBddSpec {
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
    fun `prediction screen wires aligned spot clock sync and chainlink reads`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("alignPredictionToSpot"))
        assertTrue(screen.contains("binanceSpotUsd"))
        assertTrue(screen.contains("syncClock()"))
        assertTrue(screen.contains("readLatestRound"))
        assertTrue(screen.contains("clockOffsetMs"))
        assertTrue(screen.contains("BscChainlinkClient"))
    }

    @Test
    fun `coin selector spot subheader chart and readout share aligned spot`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("selectedSpotPrice = alignedSpot"))
        assertTrue(screen.contains("spotPrice = alignedSpot"))
        assertTrue(screen.contains("spotPrice = alignedSpot"))
        assertTrue(screen.contains("HeaderStrip("))
    }

    @Test
    fun `decision strip odds are formatted to two decimals on load`() {
        val strip = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(strip.contains("\"%.2f%%\""))
        assertTrue(strip.contains("maxLines = 1"))
        assertTrue(strip.contains("weight(1f)"))
    }

    @Test
    fun `ledger renders aligned basis`() {
        val ledger = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/PredictionLedgerSection.kt").readText()
        assertTrue(ledger.contains("basisOf"))
        assertTrue(ledger.contains("alignmentOf"))
    }

    @Test
    fun `crosshair readout renders compact stale NONE badge`() {
        val readout = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("isBasisStale"))
        assertTrue(readout.contains("OracleSource.NONE"))
        assertTrue(readout.contains("No basis"))
        assertTrue(readout.contains("\"stale\""))
    }
}
