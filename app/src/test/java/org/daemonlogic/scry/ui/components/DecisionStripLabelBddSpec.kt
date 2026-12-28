package org.daemonlogic.scry.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DecisionStripLabelBddSpec {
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
    fun `decision strip tiles are labeled up down and market`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(source.contains("label = \"Up\""))
        assertTrue(source.contains("label = \"Down\""))
        assertTrue(source.contains("Market "))
        assertTrue(source.contains("Trade Gate: "))
        assertTrue(source.contains("Market: "))
    }
}
