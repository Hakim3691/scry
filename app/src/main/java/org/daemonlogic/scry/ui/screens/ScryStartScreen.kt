package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.ui.components.ScreenedUniverseCard
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.SpaceGrotesk
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel

/** Fixed Quick pick assets, shown in this order. */
private val QUICK_PICK_SYMBOLS = listOf("BTC", "ETH", "BNB")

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

    // Quick picks stay fixed to BTC, ETH and BNB, in that order.
    val quickPicks =
        remember(uiState?.allActiveCoins, uiState?.screenedCoins) {
            val universe = uiState?.allActiveCoins.orEmpty().ifEmpty { uiState?.screenedCoins.orEmpty() }
            QUICK_PICK_SYMBOLS
                .mapNotNull { pick ->
                    universe.firstOrNull {
                        it.symbol
                            .removeSuffix("USDT")
                            .equals(pick, ignoreCase = true)
                    }
                }.ifEmpty { universe.take(QUICK_PICK_SYMBOLS.size) }
        }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(BrandDark)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // Header: search-combo trigger + help icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(9999.dp),
                color = BrandCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("")
                    Text(
                        text = "Select Coin...",
                        color = TextSecondary,
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text("")
                }
            }
            IconButton(onClick = {}) {
                Text("")
            }
        }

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

        // Ready-state card
        androidx.compose.material3.Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors =
                androidx.compose.material3.CardDefaults
                    .cardColors(containerColor = BrandCard),
            border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("")
                    Text(
                        text = "Scry",
                        color = BrandAccent,
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    text = "Choose an asset to load live forecasts",
                    color = TextPrimary,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                Text(
                    text = "Select a coin above or tap a market below to load the live price chart, Scry's edge over market odds, and settled track record underneath.",
                    color = TextSecondary,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Default,
                    fontSize = 14.sp,
                )
                Text(
                    text = "Quick pick",
                    color = TextTertiary,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickPicks.forEach { coin ->
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = BrandSurface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
                            modifier =
                                Modifier.clickable {
                                    vm?.selectCoin(coin.symbol)
                                    onCoinSelected()
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = coin.symbol.removeSuffix("USDT"),
                                    color = TextPrimary,
                                    fontFamily = SpaceGrotesk,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                                Text(
                                    text = Formatters.formatPrice5Dec(coin.lastPrice),
                                    color = BrandAccent,
                                    fontFamily = SpaceMono,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
