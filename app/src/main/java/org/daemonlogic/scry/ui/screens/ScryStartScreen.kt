package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.daemonlogic.scry.ui.components.CoinDropdown
import org.daemonlogic.scry.ui.model.ScryQuickPick
import org.daemonlogic.scry.ui.model.ScryUiState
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

@OptIn(ExperimentalLayoutApi::class)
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

    val scryUiState = ScryUiState.START_SCREEN

    // Quick picks stay fixed to BTC, ETH and BNB, in that order.
    val universe = uiState?.allActiveCoins.orEmpty().ifEmpty { uiState?.screenedCoins.orEmpty() }
    val quickPicks =
        QUICK_PICK_SYMBOLS.mapNotNull { pick ->
            universe.firstOrNull {
                it.symbol.removeSuffix("USDT").equals(pick, ignoreCase = true)
            }
        }

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val updatedAtMs = uiState?.universeUpdatedAtMs ?: 0L

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(BrandDark)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (scryUiState.isStartScreenSingleSelector) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Asset",
                    color = TextTertiary,
                    fontFamily = FontFamily.Monospace,
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                )
                CoinDropdown(
                    coins = uiState?.allActiveCoins.orEmpty().ifEmpty { uiState?.screenedCoins.orEmpty() },
                    selectedSymbol = uiState?.selectedSymbol.orEmpty(),
                    selectedSpotPrice = uiState?.spotPrice ?: 0.0,
                    onCoinSelected = { symbol ->
                        vm?.selectCoin(symbol)
                        onCoinSelected()
                    },
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = BrandCard),
            border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Scry",
                    color = BrandAccent,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
                Text(
                    text = "Choose an asset to load live forecasts",
                    color = TextPrimary,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                Text(
                    text = "Scry compares the Chronos-3 model against live market odds for the rounds on screen.",
                    color = TextSecondary,
                    fontFamily = FontFamily.Default,
                    fontSize = 14.sp,
                )
                Text(
                    text = "Quick pick",
                    color = TextTertiary,
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickPicks.forEach { coin ->
                        Row(
                            modifier =
                                Modifier
                                    .height(44.dp)
                                    .border(1.dp, BrandBorder, RoundedCornerShape(16.dp))
                                    .background(BrandSurface, RoundedCornerShape(16.dp))
                                    .clickable {
                                        vm?.selectCoin(coin.symbol)
                                        onCoinSelected()
                                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = coin.symbol.removeSuffix("USDT"),
                                color = TextPrimary,
                                fontFamily = SpaceGrotesk,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = ScryQuickPick.priceText(coin.lastPrice, updatedAtMs, nowMs),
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
