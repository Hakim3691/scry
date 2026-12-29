package org.daemonlogic.scry.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HitRateDenominatorParityBddSpec {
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
    fun `top pill and ledger use the same settled rows`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("val validSettledRows = settledRows.filter { (it.realizedPrice ?: 0.0) > 0.0 }"))
        assertTrue(screen.contains("val upDownHit = UpDownHitRate.calculate(validSettledRows)"))
    }
}
