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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.daemonlogic.scry.data.model.ScreenedCoin
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextTertiary

/**
 * A searchable coin dropdown that stays mounted and visible after selection.
 *
 * Spec Ref: Scry PRD - CoinDropdown.
 */
@Composable
fun CoinDropdown(
    modifier: Modifier = Modifier,
    coins: List<ScreenedCoin>,
    selectedSymbol: String = "",
    onCoinSelected: (String) -> Unit = {},
    testTag: String = "coin_dropdown",
) {
    var expanded by remember { mutableStateOf(false) }
    val label = coins.firstOrNull { it.symbol == selectedSymbol }?.symbol ?: selectedSymbol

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
        Text(text = if (label.isBlank()) "Select coin" else label, color = TextPrimary)
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = "Open",
            tint = TextTertiary,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier =
                Modifier
                    .background(BrandSurface)
                    .border(1.dp, BrandBorder)
                    .heightIn(max = 300.dp),
        ) {
            if (coins.isEmpty()) {
                DropdownMenuItem(text = { Text("No coins", color = TextTertiary) }, onClick = {})
            }
            coins.forEach { coin ->
                DropdownMenuItem(
                    modifier = Modifier.testTag("coin_option_${coin.symbol}"),
                    text = { Text(coin.symbol, color = TextPrimary) },
                    onClick = {
                        onCoinSelected(coin.symbol)
                        expanded = false
                    },
                )
            }
        }
    }
}
