package org.daemonlogic.scry.ui

import org.junit.Assert.assertFalse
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
        val mapper =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/model/SnapshotPillUiState.kt").readText()
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(mapper.contains("Awaiting result"))
        assertTrue(mapper.contains("Settled (hit)"))
        assertTrue(mapper.contains("Settled (miss)"))
        assertTrue(readout.contains("settlementStatusText"))
    }

    @Test
    fun `readout shows the human readable grid labels`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        listOf(
            "Price to Beat",
            "Basis Offset",
            "Distance to Target",
            "Deviation / Range",
            "Recorded Ask / Net Edge",
            "Settlement Status",
            "Signal Tier / Sample",
        ).forEach { label -> assertTrue(readout.contains(label)) }
        assertFalse(
            "Market Up / Down moved to the Mkt Venue pill and must not duplicate in the quality band",
            readout.contains("Market Up / Down"),
        )
    }

    @Test
    fun `readout shows basis value and oracle basis field`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("Basis Offset"))
        assertTrue(readout.contains("oracleBasisOffsetUsd"))
    }
}
