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
    fun `readout shows basis unavailability and oracle basis value`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("Basis: Unavailable (Spot-only)"))
        assertTrue(readout.contains("oracleBasisOffsetUsd"))
        assertTrue(readout.contains("Basis source"))
        assertTrue(readout.contains("Staleness"))
    }

    @Test
    fun `readout shows crosshair fields`() {
        val readout =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        assertTrue(readout.contains("Timestamp:"))
        assertTrue(readout.contains("Binance Spot price:"))
        assertTrue(readout.contains("Distance to target:"))
        assertTrue(readout.contains("pUp:"))
        assertTrue(readout.contains("pDown:"))
        assertTrue(readout.contains("Yes ask:"))
        assertTrue(readout.contains("Net edge:"))
        assertTrue(readout.contains("Gate reason:"))
        assertTrue(readout.contains("Settlement:"))
    }
}
