package org.daemonlogic.scry.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Reset must restart the live evaluation work it stopped before clearing the ledger.
 *
 * Without this restart, Reset would leave the app with no active cycle and no fresh
 * evaluation until the user changed screens or manually refreshed.
 */
class AlphaPulseViewModelResetBddSpec {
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
    fun `given a selected coin when reset restarts the live cycle then a fresh evaluation starts`() {
        val evaluated = mutableListOf<String>()
        var cycleStarts = 0

        restartLiveCycleAfterLedgerReset(
            selectedSymbol = "BTCUSDT",
            startSelectedEvaluation = { symbol -> evaluated += symbol },
            startCycle = { cycleStarts++ },
        )

        assertEquals(listOf("BTCUSDT"), evaluated)
        assertEquals(0, cycleStarts)
    }

    @Test
    fun `given no selected coin when reset restarts the live cycle then the background cycle starts`() {
        val evaluated = mutableListOf<String>()
        var cycleStarts = 0

        restartLiveCycleAfterLedgerReset(
            selectedSymbol = "",
            startSelectedEvaluation = { symbol -> evaluated += symbol },
            startCycle = { cycleStarts++ },
        )

        assertTrue(evaluated.isEmpty())
        assertEquals(1, cycleStarts)
    }

    @Test
    fun `coin switch and ledger reset clear the active horizon filter`() {
        val source =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/AlphaPulseViewModel.kt")
                .readText()
        val withSelection =
            source
                .substringAfter("internal fun AlphaPulseUiState.withSelection(")
                .substringBefore("/**\n * True when a completed evaluation")
        assertTrue(
            "Switching coin must reset the horizon filter so old filters cannot hide new rows",
            withSelection.contains("horizonFilter = \"ALL\""),
        )
        val cleared =
            source
                .substringAfter("private fun AlphaPulseUiState.withClearedPredictions()")
                .substringBefore("/**\n     * §21/§29")
        assertTrue(
            "Reset must clear the horizon filter so the reload is visible",
            cleared.contains("horizonFilter = \"ALL\""),
        )
    }

    @Test
    fun `clear ledger restarts the live cycle after the database clear`() {
        val source =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/viewmodel/AlphaPulseViewModel.kt")
                .readText()
        val clearLedger =
            source
                .substringAfter("fun clearLedger()")
                .substringBefore("fun showRefreshDialog")
        val clearIndex = clearLedger.indexOf("repository.clearLedger()")
        val restartIndex = clearLedger.indexOf("restartLiveCycleAfterLedgerReset(")

        assertTrue("clearLedger must clear through the repository", clearIndex >= 0)
        assertTrue("clearLedger must restart after the repository clear", restartIndex > clearIndex)
        assertTrue(clearLedger.contains("::startSelectedCoinEvaluation"))
        assertTrue(clearLedger.contains("startAssetCycle(immediate = false)"))

        val startEvaluation =
            source
                .substringAfter("private fun startSelectedCoinEvaluation(")
                .substringBefore("private fun updateIfStillSelected")
        assertTrue(
            "selected coin restart must start the cycle loop",
            startEvaluation.contains("startAssetCycle(immediate = false)"),
        )
        assertTrue(
            "selected coin restart must launch a fresh evaluation",
            startEvaluation.contains("evaluationJob ="),
        )
    }
}
