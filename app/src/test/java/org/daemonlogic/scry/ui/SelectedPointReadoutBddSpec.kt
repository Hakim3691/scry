package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SelectedPointReadoutBddSpec {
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
    fun `readout shows pending settlement and hit miss states`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("Pending Settlement"))
        assertTrue(readout.contains("Settled (hit)"))
        assertTrue(readout.contains("Settled (miss)"))
    }

    @Test
    fun `readout shows the human readable grid labels`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        listOf(
            "Price to Beat",
            "Basis Offset",
            "Distance to Target",
            "Market Up / Down",
            "Net Edge",
            "Settlement Status",
        ).forEach { label -> assertTrue(readout.contains(label)) }
        // Chronos Up / Down is already the Up / Down decision card, so the grid omits it.
        assertTrue(!readout.contains("Chronos Up / Down"))
    }

    @Test
    fun `readout shows basis value and oracle basis field`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("Basis Offset"))
        assertTrue(readout.contains("oracleBasisOffsetUsd"))
    }
}
