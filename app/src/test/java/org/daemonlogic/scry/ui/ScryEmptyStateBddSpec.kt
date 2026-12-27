package org.daemonlogic.scry.ui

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
        assertTrue(screen.contains("Spot chart + Chronos-3 vs. Predict.fun odds"))
    }
}
