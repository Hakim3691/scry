package org.daemonlogic.scry.data.repository

import org.daemonlogic.scry.domain.PredictionTelemetryCalculator
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoundOpenBinanceAnchorBddSpec {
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
    fun `one minute kline window reaches back at least sixty five bars`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt").readText()
        val match = Regex("limit=(\\d+)").find(source.substringAfter("interval=1m"))
        val limit = match?.groupValues?.get(1)?.toInt() ?: 0
        assertTrue("1m kline depth must reach back at least 65 bars, was $limit", limit >= 65)
    }

    @Test
    fun `round open anchor uses target timestamp minus horizon`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt").readText()
        assertTrue(source.contains("val roundOpenMs = targetTimestamp - h.minutes * 60_000L"))
        assertTrue(source.contains("klines.filter { it.openTime <= roundOpenMs }.maxByOrNull { it.openTime }"))
    }

    @Test
    fun `basis and adjusted target stay anchored to round open price`() {
        val roundOpenBinance = 99.0
        val venueStart = 103.0
        val venueToBeat = 105.0
        val basis = PredictionTelemetryCalculator.basis(venueStart, roundOpenBinance)
        val adjusted = PredictionTelemetryCalculator.adjustedPriceToBeat(venueToBeat, basis)
        assertEqualsDelta(4.0, basis, 1e-12)
        assertEqualsDelta(101.0, adjusted, 1e-12)
    }

    @Test
    fun `mid round one minute closes do not change round open anchoring`() {
        val first =
            PredictionTelemetryCalculator.telemetry(
                spot = 100.0,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 99.0,
                chronosQuantiles = DoubleArray(9) { 95.0 + it },
                venuePriceToBeat = 105.0,
                venuePriceAtT = 103.0,
            )
        // Drift the live spot (mid-round 1m close) without changing the round-open anchor.
        val second =
            PredictionTelemetryCalculator.telemetry(
                spot = 101.5,
                predictedPrice = 100.0,
                expectedReturn = 0.0,
                sigma = 0.01,
                oracleReference = 99.0,
                chronosQuantiles = DoubleArray(9) { 95.0 + it },
                venuePriceToBeat = 105.0,
                venuePriceAtT = 103.0,
            )
        assertTrue("round-open anchor keeps pUp stable across mid-round spot drift", first.pUp == second.pUp)
    }

    private fun assertEqualsDelta(
        expected: Double,
        actual: Double,
        delta: Double,
    ) {
        org.junit.Assert.assertEquals(expected, actual, delta)
    }
}
