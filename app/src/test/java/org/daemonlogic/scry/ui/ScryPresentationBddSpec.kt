package org.daemonlogic.scry.ui

import org.daemonlogic.scry.ui.model.ScryQuickPick
import org.daemonlogic.scry.ui.model.ScryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScryPresentationBddSpec {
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
    fun `active forecast screen has one readout and one prediction card`() {
        val state = ScryUiState.ACTIVE_SCREEN
        assertEquals(1, state.crosshairCardCount)
        assertEquals(1, state.predictionCardCount)
        assertTrue(state.isActiveScreenSingleCard)
    }

    @Test
    fun `start screen has one asset selector`() {
        val state = ScryUiState.START_SCREEN
        assertEquals(1, state.startSelectorCount)
        assertTrue(state.isStartScreenSingleSelector)
    }

    @Test
    fun `prediction screen renders the readout and prediction cards once`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertEquals(1, screen.split("SelectedPointReadout(").size - 1)
        assertEquals(1, screen.split("PredictionLedgerSection(").size - 1)
    }

    @Test
    fun `quick pick price shows a number only while the spot snapshot is fresh`() {
        val fresh = ScryQuickPick.priceText(49196.50, 1000L, 1000L + 5_000L)
        val stale = ScryQuickPick.priceText(49196.50, 1000L, 1000L + 300_000L)
        val missing = ScryQuickPick.priceText(0.0, 1000L, 1000L + 5_000L)
        assertTrue(fresh != ScryQuickPick.PLACEHOLDER)
        assertEquals(ScryQuickPick.PLACEHOLDER, stale)
        assertEquals(ScryQuickPick.PLACEHOLDER, missing)
    }

    @Test
    fun `active screen keeps spot only endpoints and predict fun integration`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("fetchSpotPrice("))
        assertTrue(screen.contains("bindPredictionRound"))
        assertTrue(screen.contains("BscChainlinkClient"))
    }
}
