package org.daemonlogic.scry.ui

import org.daemonlogic.scry.domain.screener.ReferenceCoins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Scry PRD Feature 2 — the minimalist coin selector is live.
 *
 * The start screen shows the AlphaPulse Screened Universe selector card
 * ([org.daemonlogic.scry.ui.components.ScreenedUniverseCard]) wired to the shared
 * [org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel] state, and choosing a row
 * calls `selectCoin` so inference runs for that coin. When no live universe has
 * loaded yet, the pinned reference rows keep the combo populated.
 *
 * Spec Ref: Scry PRD Feature 2 (Minimalist Coin Selector Start State)
 */
class ScryStartScreenBddSpec {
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
    fun `given the reference universe when read then VVV is the first numbered asset with its reference price`() {
        val first = ReferenceCoins.ALL.first()
        assertEquals("VVVUSDT", first.symbol)
        assertEquals(33.649, first.lastPrice, 1e-9)
        assertEquals(listOf("VVVUSDT"), ReferenceCoins.filter("vvv").map { it.symbol })
        assertTrue(
            "The combo must fall back to reference coins when no live universe loaded",
            ReferenceCoins.filter("").isNotEmpty(),
        )
    }

    @Test
    fun `given the start screen source when read then it has a single asset dropdown and no duplicate selector`() {
        val screen =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt",
            ).readText()

        assertTrue(
            "The start screen must read the shared universe state",
            screen.contains("uiState") && screen.contains("CoinDropdown("),
        )
        assertTrue(
            "Choosing a coin must call selectCoin",
            screen.contains("selectCoin(") && screen.contains("onCoinSelected()"),
        )
        assertTrue(
            "The start screen must have exactly one asset dropdown",
            screen.split("CoinDropdown(").size - 1 == 1,
        )
        assertTrue(
            "The start screen must not render a duplicate pill selector",
            !screen.contains("Select Coin..."),
        )
        assertTrue(
            "Quick picks must use a FlowRow with equal chip heights",
            screen.contains("FlowRow(") && screen.contains("height(44.dp)"),
        )
        assertTrue(
            "Quick picks must bind prices through ScryQuickPick.priceText",
            screen.contains("ScryQuickPick.priceText"),
        )
        assertTrue(
            "The start screen must not hardcode stale quick-pick prices",
            !screen.contains("49,196.50000") && !screen.contains("1,576.40000"),
        )
    }

    @Test
    fun `given the results screen source when read then the AlphaPulse price prediction ledger is mounted with the exact columns`() {
        val screen =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt",
            ).readText()
        val ledger =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/components/PredictionLedgerSection.kt",
            ).readText()

        assertTrue(
            "The results screen must mount the AlphaPulse price prediction ledger",
            screen.contains("PredictionLedgerSection(") && screen.contains("onChangeCoin"),
        )
        listOf(
            "PRICE PREDICTION",
            "Asset",
            "Horizon",
            "Target",
            "Predicted",
            "Realized",
        ).forEach { literal ->
            assertTrue("Price ledger must keep `$literal`", ledger.contains(literal))
        }
        val readout =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt",
            ).readText()
        listOf(
            "Predicted / Realized",
            "Deviation / Range",
            "Recorded Ask / Net Edge",
            "Brier / Log Loss",
        ).forEach { literal ->
            assertTrue("Crosshair readout must keep `$literal`", readout.contains(literal))
        }
    }

    @Test
    fun `given the app root when read then the start screen receives the AlphaPulse view model and opens results after selection`() {
        val activity =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/MainActivity.kt",
            ).readText()

        assertTrue(
            "MainActivity must hand the shared view model to the start screen",
            activity.contains("ScryStartScreen(") && activity.contains("viewModel = viewModel"),
        )
        assertTrue(
            "Selecting a coin must transition to the PRICE PREDICTION results screen",
            activity.contains("onCoinSelected") && activity.contains("PredictionScreen("),
        )
    }
}
