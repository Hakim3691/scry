package org.daemonlogic.scry.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import org.daemonlogic.scry.data.model.BacktestMetrics
import org.daemonlogic.scry.engine.ReplayProvenance
import org.daemonlogic.scry.engine.SimulationHarness
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.1.4 — a completed stress-test replay populates KEY PERFORMANCE OUTPUTS.
 *
 * Given a measured provenance for the selected coin, when the benchmark renders,
 * then the metric values appear and the empty "No replay measured" text is gone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ReplayBenchmarkSyncBddSpec {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `given a completed replay for the selected coin when the benchmark renders then numbers show and the empty copy is gone`() {
        compose.setContent {
            SimulationScreen(
                metrics = BacktestMetrics(
                    capturedMoveBeforeConfirmationPct = 12.5,
                    averageInvalidationSpeedSec = 45.0,
                    orderMissRatePct = 1.0,
                    maxAdverseExcursionPct = 2.0,
                    falsePositiveInvalidationPct = 0.5
                ),
                selectedScenario = SimulationHarness().availableScenarios.first(),
                onRunScenario = {},
                selectedSymbol = "BTCUSDT",
                provenance = ReplayProvenance("BTCUSDT", candleCount = 120, measuredAtMs = 1L)
            )
        }

        compose.onNodeWithTag("replay_provenance").assertIsDisplayed()
        compose.onNodeWithTag("replay_benchmark_empty").assertDoesNotExist()
        compose.onNodeWithText("12.50%").assertExists()
    }

    @Test
    fun `given the scenario runner source when read then a completed scenario records last replay and provenance`() {
        val source = org.daemonlogic.scry.ui.RepoFiles.of(
            "app/src/main/java/org/daemonlogic/scry/ui/MainViewModel.kt"
        ).readText()

        assertTrue("Scenario replay must keep the ReplayResult", source.contains("lastReplay = replayResult"))
        assertTrue("Scenario replay must record provenance for the selected coin", source.contains("replayProvenance = if (replayResult != null"))
    }
}
