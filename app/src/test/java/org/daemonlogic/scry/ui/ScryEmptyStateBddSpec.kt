package org.daemonlogic.scry.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScryEmptyStateBddSpec {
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
    fun `empty state has a single Asset selector and no duplicate pill`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        assertTrue(screen.split("CoinDropdown(").size - 1 == 1)
        assertTrue(!screen.contains("Select Coin..."))
    }

    @Test
    fun `empty state quick picks use an equal-height FlowRow`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        assertTrue(screen.contains("FlowRow("))
        assertTrue(screen.contains("height(44.dp)"))
    }

    @Test
    fun `empty state binds quick-pick prices only through fresh Spot entries`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        assertTrue(screen.contains("ScryQuickPick.priceText"))
        assertTrue(!screen.contains("49,196.50000"))
        assertTrue(!screen.contains("1,576.40000"))
    }

    @Test
    fun `empty state keeps only the concise Spot and odds sentence`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        assertTrue(screen.contains("Choose an asset to load live forecasts"))
    }

    @Test
    fun `landing screen removes the help card and pins the disclaimer as a footer`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt").readText()
        assertFalse("The How Scry works help card must be removed", screen.contains("How Scry works"))
        assertFalse("The help toggle and its state must be removed", screen.contains("helpExpanded"))
        assertTrue("The content column must scroll above the pinned footer", screen.contains("verticalScroll"))
        assertTrue("The footer must sit below a weighted content column", screen.contains(".weight(1f)"))
        val mainCardIndex = screen.indexOf("Choose an asset to load live forecasts")
        val disclaimerIndex = screen.indexOf("For educational use only. Not financial advice.")
        assertTrue("The disclaimer must follow the main card", disclaimerIndex > mainCardIndex)
        assertTrue(
            "The disclaimer must be the last card in the screen",
            screen.lastIndexOf("Card(") < disclaimerIndex,
        )
    }
}
