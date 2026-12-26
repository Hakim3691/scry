package org.daemonlogic.scry.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.daemonlogic.scry.data.model.ScreenedCoin
import org.daemonlogic.scry.ui.components.CoinDropdown as Impl

/** Alias for [org.daemonlogic.scry.ui.components.CoinDropdown]. */
@Composable
fun CoinDropdown(
    modifier: Modifier = Modifier,
    coins: List<ScreenedCoin> = emptyList(),
    selectedSymbol: String = "",
    selectedSpotPrice: Double? = null,
    onCoinSelected: (String) -> Unit = {},
) = Impl(
    modifier = modifier,
    coins = coins,
    selectedSymbol = selectedSymbol,
    selectedSpotPrice = selectedSpotPrice,
    onCoinSelected = onCoinSelected,
)
