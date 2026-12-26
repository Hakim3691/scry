package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.model.ScreenedCoin
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextTertiary

@Composable
fun CoinDropdown(
    modifier: Modifier = Modifier,
    coins: List<ScreenedCoin>,
    selectedSymbol: String = "",
    selectedSpotPrice: Double? = null,
    onCoinSelected: (String) -> Unit = {},
    testTag: String = "coin_dropdown",
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val matches = matchesFor(coins, query)
    val label =
        if (selectedSpotPrice != null && selectedSpotPrice > 0.0) {
            "${selectedSymbol.removeSuffix("USDT")} (${Formatters.formatPrice5Dec(selectedSpotPrice)})"
        } else {
            selectedLabel(coins, selectedSymbol)
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .background(BrandCard)
                .border(1.dp, BrandBorder, RoundedCornerShape(6.dp))
                .clickable { expanded = true }
                .testTag(testTag)
                .padding(8.dp),
    ) {
        Text(text = label, color = TextPrimary)
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = "Open",
            tint = TextTertiary,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
                query = ""
            },
            modifier =
                Modifier
                    .background(BrandSurface)
                    .border(1.dp, BrandBorder)
                    .heightIn(max = 300.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search coin…", color = TextTertiary) },
                singleLine = true,
                modifier = Modifier.padding(8.dp).testTag("coin_search_input"),
            )
            if (matches.isEmpty()) {
                DropdownMenuItem(text = { Text("No coins", color = TextTertiary) }, onClick = {})
            }
            matches.forEach { coin ->
                DropdownMenuItem(
                    modifier = Modifier.testTag("coin_option_${coin.symbol}"),
                    text = {
                        Text(
                            coinLabel(coin),
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace,
                        )
                    },
                    onClick = {
                        onCoinSelected(coin.symbol)
                        expanded = false
                        query = ""
                    },
                )
            }
        }
    }
}

/** Label text shown in the closed dropdown. */
private fun selectedLabel(
    coins: List<ScreenedCoin>,
    selectedSymbol: String,
): String =
    when {
        selectedSymbol.isBlank() -> "Select coin"
        else -> coins.firstOrNull { it.symbol == selectedSymbol }?.let(::coinLabel) ?: selectedSymbol
    }

/** The visible menu rows for [query], ignoring case and surrounding whitespace. */
private fun matchesFor(
    coins: List<ScreenedCoin>,
    query: String,
): List<ScreenedCoin> {
    val term = query.trim()
    if (term.isEmpty()) return coins
    return coins.filter { it.symbol.contains(term, ignoreCase = true) }
}

/** `BTC (87250.00000)` style label for one coin row. */
private fun coinLabel(coin: ScreenedCoin): String = "${coin.symbol.removeSuffix("USDT")} (${Formatters.formatPrice5Dec(coin.lastPrice)})"
