package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DecisionStripGateHighlightBddSpec {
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
    fun `decision strip gates highlighting on Ready`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(source.contains("val gateReady = gateText == \"Ready\""))
        assertTrue(source.contains("val favoredUp = gateReady && ("))
        assertTrue(source.contains("highlighted = gateReady && favoredUp,"))
        assertTrue(source.contains("highlighted = gateReady && !favoredUp,"))
    }

    @Test
    fun `decision strip never highlights when gate is not Ready`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        // favoredUp must be gated so a non-Ready gate cannot highlight either tile.
        assertTrue(source.contains("val favoredUp = gateReady && (result.bestSide == \"UP\""))
    }
}
