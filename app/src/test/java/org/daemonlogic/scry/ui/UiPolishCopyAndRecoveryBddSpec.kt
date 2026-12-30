package org.daemonlogic.scry.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.HeaderStrip
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.components.basisRiskIndicatorCopy
import org.daemonlogic.scry.ui.components.friendlyGateReason
import org.daemonlogic.scry.ui.components.marketStatusDetail
import org.daemonlogic.scry.ui.components.marketStatusLabel
import org.daemonlogic.scry.ui.screens.ScryStartScreen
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiPolishCopyAndRecoveryBddSpec {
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
    fun `raw market status codes map to friendly copy`() {
        assertEquals("Connection issue", marketStatusLabel("FETCH_ERROR"))
        assertEquals("Not on this timeframe", marketStatusLabel("Unsupported timeframe"))
        assertEquals("Not on this coin", marketStatusLabel("Predict.fun: unsupported asset"))
        assertEquals("No open round", marketStatusLabel("Predict.fun: no active round"))
        assertEquals("No matching round", marketStatusLabel("Predict.fun round not found"))
        assertEquals("--", marketStatusLabel(null))
        assertFalse(marketStatusLabel("FETCH_ERROR").contains("FETCH"))
        assertFalse(marketStatusDetail("FETCH_ERROR").contains("FETCH"))
        assertTrue(marketStatusDetail("FETCH_ERROR").contains("Try again"))
    }

    @Test
    fun `raw gate codes map to friendly trade copy`() {
        assertEquals("Ready", friendlyGateReason("TRADE"))
        assertEquals("No trade signal", friendlyGateReason("NO TRADE"))
        assertEquals("Range too wide", friendlyGateReason("WIDE CONE"))
        assertEquals("Oracle source unavailable", friendlyGateReason("NO ORACLE PROXY"))
        assertEquals("High basis risk", friendlyGateReason("BASIS RISK"))
        assertEquals("High basis risk \u2014 no trade", basisRiskIndicatorCopy("BASIS RISK"))
        assertEquals("Basis unavailable \u2014 no trade", basisRiskIndicatorCopy("NO ORACLE PROXY"))
    }

    @Test
    fun `landing screen has no help card and disclaimer sits at the bottom`() {
        composeRule.setContent { MaterialTheme { ScryStartScreen() } }

        composeRule.onAllNodesWithText("How Scry works").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("How Scry works").assertCountEquals(0)

        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val main =
            composeRule
                .onNodeWithText("Choose an asset to load live forecasts")
                .fetchSemanticsNode()
                .boundsInRoot
        val disclaimer =
            composeRule
                .onNodeWithText("For educational use only. Not financial advice. Crypto trading carries a high risk of loss.")
                .fetchSemanticsNode()
                .boundsInRoot

        assertTrue("The footer must sit below the main card", disclaimer.top > main.bottom)
        val bottomGap = root.bottom - disclaimer.bottom
        assertTrue("The footer must be pinned near the bottom, gap=$bottomGap", bottomGap in 0f..150f)
    }

    @Test
    fun `basis gate sits on the hit row below the market status`() {
        val marketCopy = "Market: ${marketStatusLabel("FETCH_ERROR")}"
        val gateCopy = basisRiskIndicatorCopy("NO ORACLE PROXY")
        composeRule.setContent {
            MaterialTheme {
                DecisionStrip(
                    symbol = "BTCUSDT",
                    horizon = "5m",
                    priceToBeat = 100.0,
                    spotDeltaToTargetUsd = 0.1,
                    oracleBasisOffsetUsd = 0.0,
                    marketYesAskPrice = null,
                    isBasisStale = false,
                    oracleSourceLabel = "NONE",
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    pUp = 0.55,
                    pDown = 0.45,
                    marketStatus = "FETCH_ERROR",
                    marketConnected = false,
                )
            }
        }

        val hit = composeRule.onNodeWithText("Dir: -- (0/0)").fetchSemanticsNode().boundsInRoot
        val gate = composeRule.onNodeWithText(gateCopy).fetchSemanticsNode().boundsInRoot
        val market = composeRule.onNodeWithText(marketCopy).fetchSemanticsNode().boundsInRoot

        composeRule.onAllNodesWithText("BASIS RISK \u2014 NO TRADE").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market: FETCH_ERROR").assertCountEquals(0)
        assertTrue("The gate must sit below the market status line", gate.top >= market.bottom - 1f)
        assertEquals("The gate must share the Hit row", hit.center.y, gate.center.y, 2.0f)
        assertTrue("The gate must align to the right of the Hit row", gate.right >= hit.right)
    }

    @Test
    fun `header strip shows dash countdown when no round is bound`() {
        composeRule.setContent {
            MaterialTheme {
                HeaderStrip(
                    priceToBeat = null,
                    roundStartMs = 0L,
                    roundEndMs = 0L,
                )
            }
        }

        composeRule.onAllNodesWithText("Ended").assertCountEquals(0)
        composeRule.onAllNodesWithText("ENDED").assertCountEquals(0)
        composeRule.onAllNodesWithText("N/A").assertCountEquals(0)
        assertTrue(composeRule.onAllNodesWithText("--").fetchSemanticsNodes().size >= 2)
    }

    @Test
    fun `header strip marks only a past round as ended`() {
        val now = System.currentTimeMillis()
        composeRule.setContent {
            MaterialTheme {
                HeaderStrip(
                    priceToBeat = 100.0,
                    roundStartMs = now - 60_000L,
                    roundEndMs = now - 1_000L,
                )
            }
        }

        composeRule.onNodeWithText("Ended").assertExists()
    }

    @Test
    fun `expanded row shows recorded ask and the row target time`() {
        val targetMs = 1_700_000_300_000L
        val expectedTarget = SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date(targetMs))
        val row = prediction(id = "row-1", targetTimestamp = targetMs, settled = false)
        composeRule.setContent {
            MaterialTheme {
                PredictionLedgerSection(
                    horizonFilter = "ALL",
                    onFilterChange = {},
                    onClearClick = {},
                    onExportClick = {},
                    rows = listOf(row),
                    selectedPredictionId = "row-1",
                    showSettled = false,
                )
            }
        }

        composeRule.onNodeWithText(expectedTarget).assertExists()
        composeRule.onNodeWithText("Recorded Ask / Net Edge").assertExists()
        composeRule.onNodeWithText("Awaiting result", substring = true).assertExists()
        assertTrue(composeRule.onAllNodesWithText("-- / --").fetchSemanticsNodes().isNotEmpty())
        composeRule.onAllNodesWithText("-- / +0.1234").assertCountEquals(0)
        composeRule.onAllNodesWithText("0.5200").assertCountEquals(0)
        composeRule.onAllNodesWithText("Breach").assertCountEquals(0)
        composeRule.onAllNodesWithText("Pending Settlement").assertCountEquals(0)
    }

    @Test
    fun `expanded settled row labels an observed ask as recorded data`() {
        val row =
            prediction(id = "row-2", targetTimestamp = 1_700_000_300_000L, settled = true)
                .copy(inCone = false, realizedPrice = 100.5, marketYesAskPrice = 0.52)
        composeRule.setContent {
            MaterialTheme {
                PredictionLedgerSection(
                    horizonFilter = "ALL",
                    onFilterChange = {},
                    onClearClick = {},
                    onExportClick = {},
                    rows = listOf(row),
                    selectedPredictionId = "row-2",
                    showSettled = true,
                    onToggleSettled = {},
                )
            }
        }

        composeRule.onNodeWithText("Recorded Ask / Net Edge").assertExists()
        composeRule.onNodeWithText("0.5200 / +0.1234").assertExists()
        composeRule.onNodeWithText("Outside range", substring = true).assertExists()
    }

    @Test
    fun `prediction screen binds strip header and decision strip to the same selected row`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        assertTrue(screen.contains("val stripAligned = stripRow?.let { alignedFor(it) }"))
        assertTrue(screen.contains("priceToBeat = stripRow?.venuePriceToBeat ?: stripAligned?.priceToBeatSpotUsd ?: stripRow?.basePrice"))
        assertTrue(screen.contains("spotDeltaToTargetUsd = stripAligned?.spotDeltaToTargetUsd"))
        assertTrue(screen.contains("oracleBasisOffsetUsd = stripAligned?.oracleBasisOffsetUsd"))
        assertFalse(screen.contains("priceToBeat = alignedSpotState.priceToBeatSpotUsd"))
        assertTrue(screen.contains("LaunchedEffect(rows.isEmpty()) { if (rows.isEmpty()) stripIndex = 0 }"))
    }

    @Test
    fun `historical lock bar sits between decision strip and crosshair readout`() {
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()
        val header = screen.substring(0, screen.indexOf("CoinDropdown("))
        assertFalse("Lock banner must not sit in the top header", header.contains("Historical mode locked"))
        assertEquals("Lock banner must render once", 1, screen.split("Historical mode locked").size - 1)
        val lockIndex = screen.indexOf("text = \"Historical mode locked\"")
        val decisionIndex = screen.indexOf("DecisionStrip(")
        val readoutIndex = screen.indexOf("SelectedPointReadout(")
        assertTrue("Lock bar must follow the Up/Down decision strip", lockIndex > decisionIndex)
        assertTrue("Lock bar must precede the crosshair readout", lockIndex < readoutIndex)
        assertTrue(screen.contains("settlementSnapshot = null"))
        assertTrue(screen.contains("selectedPredictionId = null"))
    }

    @Test
    fun `raw technical copy does not reach prediction surfaces`() {
        val strip = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        val readout = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt").readText()
        val ledger =
            repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/PredictionLedgerSection.kt").readText()
        val screen = repoFile("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt").readText()

        assertFalse(strip.contains("\"FETCH_ERROR\""))
        assertFalse(readout.contains("\"FETCH_ERROR\""))
        assertFalse(strip.contains("BASIS RISK"))
        assertFalse(ledger.contains("\"Breach\""))
        assertFalse(ledger.contains("\"Yes Ask / Net Edge\""))
        assertFalse(screen.contains("Inference error"))
        assertFalse(screen.contains("Basis: N/A"))
    }

    private fun prediction(
        id: String,
        targetTimestamp: Long,
        settled: Boolean,
    ): PredictionEntity =
        PredictionEntity(
            id = id,
            symbol = "BTCUSDT",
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
            settled = settled,
            netEdge = 0.1234,
            oracleBasisOffsetUsd = 0.0,
        )
}
