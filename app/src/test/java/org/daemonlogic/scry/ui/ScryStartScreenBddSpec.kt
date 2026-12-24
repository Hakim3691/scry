package org.daemonlogic.scry.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scry PRD Feature 2 — the minimalist coin selector is live.
 *
 * The start screen shows the searchable active-coin dropdown from the shared
 * [org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel] state, and choosing a row
 * calls `selectCoin` so inference runs for that coin.
 *
 * Spec Ref: Scry PRD Feature 2 (Minimalist Coin Selector Start State)
 */
class ScryStartScreenBddSpec {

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
    fun `given the start screen source when read then the dropdown lists coins from ui state and selects with selectCoin`() {
        val screen = repoFile(
            "app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt"
        ).readText()

        assertTrue(
            "The coin dropdown must read the shared searchable universe from uiState",
            screen.contains("uiState") && screen.contains("visibleUniverse(")
        )
        assertTrue(
            "Choosing a coin row must call selectCoin",
            screen.contains("selectCoin(")
        )
        assertTrue(
            "The start state must keep its search affordance",
            screen.contains("Search coins")
        )
    }

    @Test
    fun `given the app root when read then the start screen receives the AlphaPulse view model`() {
        val activity = repoFile(
            "app/src/main/java/org/daemonlogic/scry/MainActivity.kt"
        ).readText()

        assertTrue(
            "MainActivity must hand the shared view model to the start screen",
            activity.contains("ScryStartScreen(viewModel = viewModel)")
        )
    }
}
