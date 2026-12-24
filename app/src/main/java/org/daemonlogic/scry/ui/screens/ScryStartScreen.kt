package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.ui.components.ScreenedUniverseCard
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel

/**
 * Minimalist start state: the AlphaPulse screened-universe selector card.
 *
 * The card holds the searchable active-coin combo dropdown (SHOW ALL, <= $10 Only,
 * ACTIVE UNIVERSE, numbered assets with reference prices, Verified badge). When no
 * live universe has loaded yet, [org.daemonlogic.scry.domain.screener.UniverseCatalog]
 * falls back to the pinned reference coins so the combo is never empty.
 *
 * Spec Ref: Scry PRD Feature 2 (Minimalist Coin Selector Start State).
 */
@Composable
fun ScryStartScreen(
    viewModel: AlphaPulseViewModel? = null,
    alphaPulseViewModel: AlphaPulseViewModel? = viewModel,
    scrollState: Any? = null,
    onCoinSelected: () -> Unit = {},
) {
    val vm = alphaPulseViewModel ?: viewModel
    val uiState by (
        vm?.uiState?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(null) }
    )

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(BrandDark)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChronosDownloadBanner(uiState = uiState, onRetry = { vm?.retryChronosDownload() })

        ScreenedUniverseCard(
            modifier = Modifier.fillMaxWidth(),
            screenedCoins = uiState?.screenedCoins.orEmpty(),
            allActiveCoins = uiState?.allActiveCoins.orEmpty(),
            selectedSymbol = uiState?.selectedSymbol.orEmpty(),
            under10Only = uiState?.under10Only ?: false,
            liveSpotPrice = uiState?.spotPrice ?: 0.0,
            showAllActive = uiState?.showAllActive ?: false,
            onSelectCoin = { symbol ->
                vm?.selectCoin(symbol)
                onCoinSelected()
            },
            onToggleUnder10 = { vm?.toggleUnder10Only(it) },
            onToggleShowAll = { vm?.toggleShowAllUniverse(it) },
            onExportUniverseClick = { vm?.export4TabUniverseCsv() },
        )
    }
}
