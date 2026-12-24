package org.daemonlogic.scry.ui.components

/**
 * The screened-universe coin selector card.
 *
 * Ported from AlphaPulse (TopWorkspaceCards.ScreenedUniverseCard and
 * UniverseSelectionLabel) so the Scry start screen uses the exact same selector
 * UI and filtering logic: SHOW ALL, ACTIVE ONLY, ACTIVE UNIVERSE, the searchable
 * combo dropdown with numbered assets and the Verified badge.
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.model.ScreenedCoin
import org.daemonlogic.scry.domain.screener.UniverseCatalog
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary

@Composable
fun ScreenedUniverseCard(
    modifier: Modifier = Modifier,
    screenedCoins: List<ScreenedCoin>,
    /** Full active universe for SHOW ALL; defaults to the screened rows when omitted. */
    allActiveCoins: List<ScreenedCoin> = emptyList(),
    selectedSymbol: String,
    under10Only: Boolean,
    /** C-99: used when the selected row has no usable price of its own. */
    liveSpotPrice: Double = 0.0,
    /** v1.1.3: false applies the quant screen; true shows every active pair. */
    showAllActive: Boolean = false,
    onSelectCoin: (String) -> Unit,
    onToggleUnder10: (Boolean) -> Unit,
    onToggleShowAll: (Boolean) -> Unit = {},
    onExportUniverseClick: () -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var highlight by remember { mutableStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    // The active-universe switch only narrows the chooser; the selected coin is always
    // offered so neither filter can make the coin the operator is inspecting inaccessible.
    val visibleCoins =
        UniverseSelectionLabel.visible(
            screens = screenedCoins,
            selectedSymbol = selectedSymbol,
            under10Only = under10Only,
            showAllActive = showAllActive,
            activeCoins = allActiveCoins,
        )
    val matches =
        remember(visibleCoins, query) {
            UniverseSelectionLabel.matches(visibleCoins, query)
        }

    fun choose(symbol: String) {
        onSelectCoin(symbol)
        expanded = false
        query = ""
        highlight = 0
    }

    LaunchedEffect(expanded) {
        if (expanded) runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(BrandSurface)
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = UniverseSelectionLabel.title(showAllActive),
                    color = TextTertiary,
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("universe_card_title"),
                )

                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // SHOW ALL toggle: reveal every active pair and bypass the quant screen.
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (showAllActive) BrandAccent.copy(alpha = 0.2f) else BrandCard)
                                .border(
                                    1.dp,
                                    if (showAllActive) BrandAccent.copy(alpha = 0.4f) else BrandBorder,
                                    RoundedCornerShape(4.dp),
                                ).clickable { onToggleShowAll(!showAllActive) }
                                .testTag("universe_show_all")
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (showAllActive) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Active",
                                tint = BrandAccent,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                        Text(
                            text = "SHOW ALL",
                            color = if (showAllActive) BrandAccent else TextSecondary,
                            fontSize = 7.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    // <= $10 toggle chip
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (under10Only) BrandAccent.copy(alpha = 0.2f) else BrandCard)
                                .border(1.dp, if (under10Only) BrandAccent.copy(alpha = 0.4f) else BrandBorder, RoundedCornerShape(4.dp))
                                .clickable { onToggleUnder10(!under10Only) }
                                .testTag("universe_under10")
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (under10Only) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Active",
                                tint = BrandAccent,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                        Text(
                            text = "ACTIVE Only",
                            color = if (under10Only) BrandAccent else TextSecondary,
                            fontSize = 7.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    // The universe export lives in this header.
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(BrandCard)
                                .border(1.dp, BrandBorder, RoundedCornerShape(4.dp))
                                .clickable { onExportUniverseClick() }
                                .testTag("universe_export")
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "ACTIVE UNIVERSE",
                            tint = BrandBullish,
                            modifier = Modifier.size(9.dp),
                        )
                        Text(
                            text = "ACTIVE UNIVERSE",
                            color = BrandBullish,
                            fontSize = 7.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Dropdown trigger button
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(BrandCard)
                        .border(1.dp, BrandBorder, RoundedCornerShape(6.dp))
                        .clickable {
                            expanded = true
                            query = ""
                            highlight = 0
                        }.testTag("universe_selector_trigger")
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val displayLabel =
                        UniverseSelectionLabel.of(
                            selectedSymbol = selectedSymbol,
                            coins = visibleCoins,
                            liveSpotPrice = liveSpotPrice,
                        )

                    Text(
                        text = displayLabel,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Open Dropdown",
                        tint = TextTertiary,
                    )
                }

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
                            .heightIn(max = 320.dp),
                ) {
                    // Searchable combobox: type-to-filter with keyboard navigation
                    // (Up / Down / Enter / Escape).
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            highlight = 0
                        },
                        placeholder = {
                            Text("Search coin\u2026", color = TextTertiary, fontSize = 11.sp)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions =
                            KeyboardActions(
                                onSearch = { matches.getOrNull(highlight)?.let { choose(it.symbol) } },
                            ),
                        modifier =
                            Modifier
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .widthIn(min = 240.dp)
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionDown -> {
                                            if (matches.isNotEmpty()) {
                                                highlight = (highlight + 1).coerceAtMost(matches.lastIndex)
                                            }
                                            true
                                        }
                                        Key.DirectionUp -> {
                                            if (matches.isNotEmpty()) highlight = (highlight - 1).coerceAtLeast(0)
                                            true
                                        }
                                        Key.Enter, Key.NumPadEnter -> {
                                            matches.getOrNull(highlight)?.let { choose(it.symbol) }
                                            true
                                        }
                                        Key.Escape -> {
                                            expanded = false
                                            query = ""
                                            true
                                        }
                                        else -> false
                                    }
                                }.testTag("universe_search_input"),
                    )

                    if (matches.isEmpty()) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text =
                                        if (allActiveCoins.isEmpty()) {
                                            "Loading active universe..."
                                        } else {
                                            "No matching coin"
                                        },
                                    color = TextTertiary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                )
                            },
                            onClick = {},
                        )
                    }

                    matches.forEachIndexed { idx, coin ->
                        DropdownMenuItem(
                            modifier =
                                Modifier
                                    .background(if (idx == highlight) BrandCard else Color.Transparent)
                                    .testTag("universe_option_${coin.symbol}"),
                            text = {
                                Text(
                                    text = "${idx + 1}. ${coin.symbol.replace("USDT", "")} (${formatPrice(coin.lastPrice)})",
                                    color = if (coin.symbol == selectedSymbol) BrandAccent else TextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                )
                            },
                            onClick = { choose(coin.symbol) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = UniverseSelectionLabel.footer(showAllActive),
                    color = TextTertiary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("universe_card_footer"),
                )
                Text(
                    text = UniverseSelectionLabel.badge(visibleCoins.size),
                    color = BrandAccent,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("universe_card_badge"),
                )
            }
        }
    }
}

fun formatPrice(value: Double): String = Formatters.formatPrice5Dec(value)

/**
 * C-99/C-62 — what the universe selector says, and which rows it offers.
 *
 * Ported from AlphaPulse so the trigger, footer, badge and filtering match the
 * source UI exactly.
 */
object UniverseSelectionLabel {
    const val SCANNING = "Scanning Universe..."
    const val SELECT = "Select Coin..."
    const val SCREENED_TITLE = "SCREENED UNIVERSE"
    const val ALL_ACTIVE_TITLE = "ALL ACTIVE"
    const val SCREENED_FOOTER = "Calmar > 0 & Sharpe > 0"
    const val ALL_ACTIVE_FOOTER = "Active Pairs Only (Quant Bypassed)"

    /** Dynamic card header: the quant screen off reads ALL ACTIVE. */
    fun title(showAllActive: Boolean): String = if (showAllActive) ALL_ACTIVE_TITLE else SCREENED_TITLE

    /** Dynamic footer that states which filter produced the list. */
    fun footer(showAllActive: Boolean): String = if (showAllActive) ALL_ACTIVE_FOOTER else SCREENED_FOOTER

    /** Dynamic badge counting the rows the chooser currently offers. */
    fun badge(visibleCount: Int): String = "$visibleCount Verified"

    fun of(
        selectedSymbol: String,
        coins: List<ScreenedCoin>,
        liveSpotPrice: Double,
    ): String {
        if (selectedSymbol.isBlank()) {
            return if (coins.isEmpty()) SCANNING else SELECT
        }
        val symbol = selectedSymbol.replace("USDT", "")
        val rowPrice = coins.firstOrNull { it.symbol == selectedSymbol }?.lastPrice ?: 0.0
        val price = if (rowPrice > 0.0) rowPrice else liveSpotPrice
        return if (price > 0.0) "$symbol (${formatPrice(price)})" else symbol
    }

    /**
     * The rows the chooser offers under both switches and the type-to-filter query.
     * [UniverseCatalog] owns the ordering so the ViewModel and the card cannot drift apart.
     */
    fun visible(
        screens: List<ScreenedCoin>,
        selectedSymbol: String,
        under10Only: Boolean,
        showAllActive: Boolean,
        activeCoins: List<ScreenedCoin> = emptyList(),
        query: String = "",
    ): List<ScreenedCoin> =
        UniverseCatalog.visible(
            screenedCoins = screens,
            activeCoins = activeCoins,
            selectedSymbol = selectedSymbol,
            under10Only = under10Only,
            showAllActive = showAllActive,
            query = query,
        )

    /** Case-insensitive symbol search used by the dropdown and tests. */
    fun matches(
        rows: List<ScreenedCoin>,
        query: String,
    ): List<ScreenedCoin> {
        val term = query.trim()
        return if (term.isEmpty()) {
            rows
        } else {
            rows.filter { it.symbol.contains(term, ignoreCase = true) }
        }
    }

    fun dropdown(
        coins: List<ScreenedCoin>,
        selectedSymbol: String,
        under10Only: Boolean,
    ): List<ScreenedCoin> {
        if (!under10Only) return coins
        val under = coins.filter { it.lastPrice <= 10.0 }
        return if (under.any { it.symbol == selectedSymbol }) {
            under
        } else {
            coins.filter { it.symbol == selectedSymbol } + under
        }
    }
}
