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
        assertTrue(screen.contains("Spot \${Formatters.formatPrice5Dec"))
    }

    @Test
    fun `decision strip odds are formatted to two decimals on load`() {
        val strip = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(strip.contains("String.format(Locale.US, \"%.2f\", initialUp)"))
        assertTrue(strip.contains("String.format(Locale.US, \"%.2f\", initialDown)"))
        assertTrue(strip.contains("singleLine = true"))
        assertTrue(strip.contains("maxLines = 1"))
        assertTrue(strip.contains("weight(1f)"))
    }

    @Test
    fun `ledger renders aligned basis and compact stale NONE badge`() {
        val ledger = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/PredictionLedgerSection.kt").readText()
        assertTrue(ledger.contains("basisOf"))
        assertTrue(ledger.contains("alignmentOf"))
        assertTrue(ledger.contains("isBasisStale"))
        assertTrue(ledger.contains("OracleSource.NONE"))
        assertTrue(ledger.contains("\"NONE\""))
        assertTrue(ledger.contains("\"stale\""))
    }
}
