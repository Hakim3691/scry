package org.daemonlogic.scry.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.PredictionLedgerSection
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Fail-closed UI rendering: no LIVE badge, no market odds, and no positive Net Edge
 * when no complete, fresh market quote is bound.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StrictQuoteUiBddSpec {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `unbound readout shows dash net edge instead of a stored positive value`() {
        val row = prediction(settled = false, netEdge = 0.2938)
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 100.0,
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    marketStatus = "Predict.fun: no active round",
                    marketConnected = false,
                )
            }
        }

        composeRule.onNodeWithText("Net Edge").assertExists()
        assertTrue(composeRule.onAllNodesWithText("--").fetchSemanticsNodes().isNotEmpty())
        composeRule.onAllNodesWithText("+0.2938").assertCountEquals(0)
        composeRule.onNodeWithText("-- / --").assertExists()
    }

    @Test
    fun `partial live decision strip stays market dash and not live`() {
        composeRule.setContent {
            MaterialTheme {
                DecisionStrip(
                    symbol = "BNB",
                    horizon = "5m",
                    priceToBeat = 460.70,
                    spotDeltaToTargetUsd = 0.80,
                    oracleBasisOffsetUsd = 0.0,
                    marketYesAskPrice = null,
                    isBasisStale = false,
                    marketImpliedUpProb = 0.935,
                    marketImpliedDownProb = null,
                    pUp = 0.4532,
                    pDown = 0.5468,
                    marketStatus = "Stale",
                    marketConnected = false,
                )
            }
        }

        composeRule.onAllNodesWithText("Market --").assertCountEquals(2)
        composeRule.onAllNodesWithText("Market: LIVE").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market 93.50%").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market 6.50%").assertCountEquals(0)
    }

    @Test
    fun `ledger expanded row hides net edge when no observed quote is bound`() {
        val row = prediction(settled = false, netEdge = 0.2938)
        composeRule.setContent {
            MaterialTheme {
                PredictionLedgerSection(
                    horizonFilter = "ALL",
                    onFilterChange = {},
                    onClearClick = {},
                    onExportClick = {},
                    rows = listOf(row),
                    selectedPredictionId = row.id,
                    showSettled = false,
                )
            }
        }

        composeRule.onNodeWithText("Recorded Ask / Net Edge").assertExists()
        assertTrue(composeRule.onAllNodesWithText("-- / --").fetchSemanticsNodes().isNotEmpty())
        composeRule.onAllNodesWithText("-- / +0.2938").assertCountEquals(0)
    }

    @Test
    fun `crosshair readout uses active round venue price to beat and distance`() {
        val row =
            prediction(settled = false, netEdge = 0.0).copy(
                basePrice = 457.70,
                venuePriceToBeat = 457.95,
            )
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 457.80,
                )
            }
        }

        composeRule.onNodeWithText("$457.95000").assertExists()
        composeRule.onAllNodesWithText("$457.70000").assertCountEquals(0)
        composeRule.onNodeWithText("-0.15000").assertExists()
        composeRule.onAllNodesWithText("0.10000").assertCountEquals(0)
    }

    @Test
    fun `historical locked readout without observed quote hides net edge`() {
        val row = prediction(settled = true, netEdge = 0.2938)
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 100.0,
                    isHistoricalLocked = true,
                    settlementSnapshot = row.toSettlementSnapshot(),
                    marketImpliedUpProb = 0.935,
                    marketImpliedDownProb = 0.065,
                )
            }
        }

        composeRule.onAllNodesWithText("+0.2938").assertCountEquals(0)
        composeRule.onNodeWithText("-- / --").assertExists()
        assertTrue(composeRule.onAllNodesWithText("--").fetchSemanticsNodes().isNotEmpty())
    }

    private fun prediction(
        settled: Boolean,
        netEdge: Double,
    ): PredictionEntity =
        PredictionEntity(
            id = "row-strict",
            symbol = "BNBUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = 301_000L,
            basePrice = 460.70,
            predictedPrice = 461.50,
            upperBound = 462.0,
            lowerBound = 460.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = settled,
            inCone = if (settled) true else null,
            realizedPrice = if (settled) 461.20 else null,
            netEdge = netEdge,
        )
}
