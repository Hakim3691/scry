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
    fun `given the start screen source when read then the screened universe card lists coins from ui state and selects with selectCoin`() {
        val screen =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/screens/ScryStartScreen.kt",
            ).readText()
        val card =
            repoFile(
                "app/src/main/java/org/daemonlogic/scry/ui/components/ScreenedUniverseCard.kt",
            ).readText()

        assertTrue(
            "The start screen must read the shared universe state",
            screen.contains("uiState") && screen.contains("ScreenedUniverseCard("),
        )
        assertTrue(
            "Choosing a coin row must call selectCoin",
            screen.contains("selectCoin(") && card.contains("onSelectCoin("),
        )
        assertTrue(
            "The selector must keep the AlphaPulse searchable combo affordance",
            card.contains("universe_selector_trigger") && card.contains("Search coin"),
        )
        assertTrue(
            "The selector must keep the AlphaPulse universe switches and filters",
            card.contains("SHOW ALL") &&
                card.contains("Only") &&
                card.contains("ACTIVE UNIVERSE") &&
                card.contains("UniverseSelectionLabel.visible("),
        )
        assertTrue(
            "The dropdown rows must be numbered with reference prices",
            card.contains("universe_option_") && card.contains("formatPrice(coin.lastPrice)"),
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
            "HORIZON FILTER:",
            "ASSET",
            "HORIZON",
            "TARGET TIME",
            "PREDICTED",
            "REALIZED",
            "DEVIATION",
            "CONE STATUS",
            "SGD LEARNING ACTION",
        ).forEach { literal ->
            assertTrue("Price ledger must keep `$literal`", ledger.contains(literal))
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
