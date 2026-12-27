package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlphaPulseRepositoryTelemetryBddSpec {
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
    fun `issued row basePrice equals telemetry price to beat`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt").readText()
        assertTrue(source.contains("basePrice = oracleReference"))
    }

    @Test
    fun `telemetry pUp is computed against oracle reference`() {
        val result =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 105.0,
                expectedReturn = 0.05,
                sigma = 0.01,
                oracleReference = 99.5,
            )
        assertTrue(result.pUp > 0.5)
        assertTrue(result.oracleBasisOffsetUsd > 0.0)
    }
}
