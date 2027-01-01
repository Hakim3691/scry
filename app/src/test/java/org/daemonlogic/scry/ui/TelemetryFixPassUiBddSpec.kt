package org.daemonlogic.scry.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.daemonlogic.scry.ui.components.basisRiskIndicatorCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TelemetryFixPassUiBddSpec {
    @get:Rule
    val composeRule = createComposeRule()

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
    fun `zero timestamp readout renders dashes instead of epoch time`() {
        val row = prediction(targetTimestamp = 0L)
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 100.0,
                    rowBindingLabel = "Live: --",
                )
            }
        }

        composeRule.onAllNodesWithText("--").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        composeRule.onAllNodesWithText("00:00:00").assertCountEquals(0)
        composeRule.onAllNodesWithText("[LIVE] --").assertCountEquals(1)
        composeRule.onAllNodesWithText("Live: --").assertCountEquals(0)
    }

    @Test
    fun `locked snapshot readout shows locked row provenance badge and frozen values`() {
        val row =
            prediction(targetTimestamp = 301_000L).copy(
                settled = true,
                realizedPrice = 470.30,
                predictedPrice = 470.68,
                inCone = true,
                errorPct = 0.05,
            )
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 469.40,
                    isHistoricalLocked = true,
                    settlementSnapshot = row.toSettlementSnapshot(),
                    rowBindingLabel = "Locked: 20:40",
                )
            }
        }

        composeRule.onNodeWithText("[LOCKED]", substring = true).assertExists()
        composeRule.onAllNodesWithText("Locked: 20:40").assertCountEquals(0)
        composeRule.onNodeWithText("$470.68", substring = true).assertExists()
        composeRule.onNodeWithText("$470.30", substring = true).assertExists()
    }

    @Test
    fun `chart pill uses Spot with live or locked qualifier and never Spot Final`() {
        val chart = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SpotPredictionOverlayChart.kt").readText()
        assertFalse(chart.contains("\"Spot/Final\""))
        assertTrue(chart.contains("Spot \\u00b7 Locked"))
        assertTrue(chart.contains("Spot \\u00b7 Live"))
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("rowBindingLabel"))
        assertTrue(screen.contains("freezeReferenceMs"))
        assertTrue(screen.contains("clearPredictionMarket("))
        assertTrue(screen.contains("\"historical_locked\""))
    }

    @Test
    fun `decision strip copy uses standardized em dash basis warnings`() {
        assertEquals("High basis risk \u2014 no trade", basisRiskIndicatorCopy("BASIS RISK"))
        assertEquals("Basis unavailable \u2014 no trade", basisRiskIndicatorCopy("NO ORACLE PROXY"))
        assertEquals("Basis delayed \u2014 no trade", basisRiskIndicatorCopy("STALE BASIS"))
    }

    private fun prediction(targetTimestamp: Long): PredictionEntity =
        PredictionEntity(
            id = "row-ui-1",
            symbol = "BNBUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = targetTimestamp,
            basePrice = 100.0,
            predictedPrice = 101.0,
            upperBound = 102.0,
            lowerBound = 99.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = false,
        )
}
