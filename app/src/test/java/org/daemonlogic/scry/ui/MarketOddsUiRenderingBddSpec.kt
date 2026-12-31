package org.daemonlogic.scry.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.DecisionStrip
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Rendered readout checks for rounds without an observed Predict.fun quote.
 *
 * The old 52 / 48 baseline must not appear in degraded or historical surfaces.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarketOddsUiRenderingBddSpec {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `historical locked readout without observed quote shows dashes`() {
        val row = prediction(settled = true)
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 100.0,
                    isHistoricalLocked = true,
                    settlementSnapshot = row.toSettlementSnapshot(),
                    marketImpliedUpProb = 0.52,
                    marketImpliedDownProb = 0.48,
                )
            }
        }

        assertTrue(composeRule.onAllNodesWithText("-- / --").fetchSemanticsNodes().isNotEmpty())
        composeRule.onAllNodesWithText("52.00% / 48.00%").assertCountEquals(0)
    }

    @Test
    fun `degraded fetch error readout without quote shows dashes`() {
        val row = prediction(settled = false)
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(
                    prediction = row,
                    aligned = null,
                    spotPrice = 100.0,
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    marketStatus = "FETCH_ERROR",
                    marketConnected = false,
                )
            }
        }

        assertTrue(composeRule.onAllNodesWithText("-- / --").fetchSemanticsNodes().isNotEmpty())
        composeRule.onAllNodesWithText("52.00% / 48.00%").assertCountEquals(0)
    }

    @Test
    fun `degraded fetch error decision strip shows dashes and friendly status`() {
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
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    pUp = 0.55,
                    pDown = 0.45,
                    marketStatus = "FETCH_ERROR",
                    marketConnected = false,
                )
            }
        }

        composeRule.onAllNodesWithText("Market --").assertCountEquals(2)
        composeRule.onNodeWithText("Market: Connection issue").assertExists()
        composeRule.onAllNodesWithText("Market: FETCH_ERROR").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market 52.00%").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market 48.00%").assertCountEquals(0)
    }

    @Test
    fun `degraded decision strip marks an observed quote as stale`() {
        composeRule.setContent {
            MaterialTheme {
                DecisionStrip(
                    symbol = "BTCUSDT",
                    horizon = "5m",
                    priceToBeat = 100.0,
                    spotDeltaToTargetUsd = 0.1,
                    oracleBasisOffsetUsd = 0.0,
                    marketYesAskPrice = 0.52,
                    isBasisStale = false,
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    pUp = 0.55,
                    pDown = 0.45,
                    marketStatus = "FETCH_ERROR",
                    marketConnected = false,
                )
            }
        }

        composeRule.onNodeWithText("Market: Connection issue").assertExists()
        composeRule.onNodeWithText("Stale 52.00%").assertExists()
        composeRule.onNodeWithText("Stale 48.00%").assertExists()
        composeRule.onAllNodesWithText("Market 52.00%").assertCountEquals(0)
        composeRule.onAllNodesWithText("Market 48.00%").assertCountEquals(0)
    }

    private fun prediction(settled: Boolean): PredictionEntity =
        PredictionEntity(
            id = "row-1",
            symbol = "BTCUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = 301_000L,
            basePrice = 100.0,
            predictedPrice = 101.0,
            upperBound = 102.0,
            lowerBound = 99.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = settled,
            inCone = if (settled) true else null,
            realizedPrice = if (settled) 100.5 else null,
        )
}
