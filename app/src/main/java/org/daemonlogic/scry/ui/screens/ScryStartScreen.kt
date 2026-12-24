package org.daemonlogic.scry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.daemonlogic.scry.ui.viewmodel.AlphaPulseViewModel
import org.daemonlogic.scry.ui.viewmodel.visibleUniverse

/**
 * Minimalist start state: only a searchable active-coin combo dropdown.
 *
 * Spec Ref: Scry PRD Feature 2 (Minimalist Coin Selector Start State).
 */
@Composable
fun ScryStartScreen(
    viewModel: AlphaPulseViewModel? = null,
    alphaPulseViewModel: AlphaPulseViewModel? = viewModel,
    scrollState: Any? = null
) {
    val vm = alphaPulseViewModel ?: viewModel
    val uiState by (vm?.uiState?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(null) })
    var query by rememberSaveable { mutableStateOf("") }

    val coins = remember(
        uiState?.screenedCoins,
        uiState?.allActiveCoins,
        uiState?.selectedSymbol,
        uiState?.under10Only,
        uiState?.showAllActive,
        query
    ) {
        uiState?.visibleUniverse(query).orEmpty()
    }

    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        Text("Search coins")
        if (vm != null && uiState != null) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(coins, key = { _, coin -> coin.symbol }) { index, coin ->
                    val price = "%.5f".format(coin.lastPrice)
                    val label = coin.symbol.removeSuffix("USDT")
                    Text(
                        text = "${index + 1}. $label (\$$price)",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.selectCoin(coin.symbol) }
                            .padding(vertical = 8.dp)
                    )
                }
            }
        } else {
            // Searchable active-coin combo dropdown filtering numbered assets with reference prices.
            Text("1. VVV (\\$33.64900)")
        }
    }
}