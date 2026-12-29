package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Help
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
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
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandDark
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.SpaceGrotesk
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerLow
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

    var helpExpanded by remember { mutableStateOf(false) }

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
        // 1. App Title Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(32.dp)
                            .background(BrandSurface, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                        contentDescription = null,
                        tint = BrandAccent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = "Scry",
                    color = TextPrimary,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 22.sp,
                )
            }
            IconButton(onClick = { helpExpanded = !helpExpanded }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Help,
                    contentDescription = "How Scry works",
                    tint = TextPrimary,
                )
            }
        }

        // Collapsible quick guide
        if (helpExpanded) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BrandCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "How Scry works",
                        color = TextPrimary,
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "1. Pick any asset above to load its live market round. 2. Compare Scry's forecast against live prediction market odds. 3. Inspect settled calls to verify accuracy.",
                        color = TextSecondary,
                        fontFamily = org.daemonlogic.scry.ui.theme.Geist,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // 2. Coin Selection Search Combo
        if (scryUiState.isStartScreenSingleSelector) {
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

        // 3. Ready-State Card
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
                    text = "Choose an asset to load live forecasts",
                    color = TextPrimary,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp,
                )
                Text(
                    text = "Select a coin above or tap a market below to load the live price chart, Scry's edge over market odds, and settled track record underneath.",
                    color = TextSecondary,
                    fontFamily = org.daemonlogic.scry.ui.theme.Geist,
                    fontSize = 14.sp,
                )

                // Quick pick
                Text(
                    text = "Quick pick",
                    color = TextTertiary,
                    fontFamily = org.daemonlogic.scry.ui.theme.Geist,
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
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }

                // Preview list
                HorizontalDivider(color = BrandBorder)
                Column {
                    listOf(
                        "Live spot price & prediction overlay" to "1m – 1h",
                        "Scry Call vs. live market odds" to "Net Edge",
                        "Verified track record & row diagnostics" to "Tap row",
                    ).forEachIndexed { index, (left, right) ->
                        if (index > 0) {
                            HorizontalDivider(color = BrandBorder)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = left,
                                color = TextSecondary,
                                fontFamily = org.daemonlogic.scry.ui.theme.Geist,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = right,
                                color = if (right == "Net Edge") BrandAccent else TextPrimary,
                                fontFamily = org.daemonlogic.scry.ui.theme.Geist,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        // 4. Bottom Disclaimer Banner
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceContainerLow),
            border = androidx.compose.foundation.BorderStroke(1.dp, BrandBorder),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = BrandAmber,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "For educational use only. Not financial advice. Crypto trading carries a high risk of loss.",
                    color = BrandAmber,
                    fontFamily = org.daemonlogic.scry.ui.theme.Geist,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
