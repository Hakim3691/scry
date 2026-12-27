package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.TextTertiary

/**
 * Phase 1 §2: the responsive ledger table.
 *
 * The price and pattern ledgers clipped their headers on a standard Android
 * viewport ("TED PATTERN", "SGD LEARNIN") because every column lived in one
 * horizontal scroll. The asset/horizon columns are now pinned and the remaining
 * columns scroll together: one shared [androidx.compose.foundation.ScrollState] drives
 * every row, so the table never desynchronises and the identity of a row is always
 * visible.
 *
 * Ported from AlphaPulse (Phase 1 §2 Price & Pattern Ledgers).
 */

/** One body row: the pinned cells and the horizontally scrolling cells. */
data class LedgerPinnedRow(
    val pinned: @Composable RowScope.() -> Unit,
    val scroll: @Composable RowScope.() -> Unit,
    val selected: Boolean = false,
    val hovered: Boolean = false,
    val onClick: (() -> Unit)? = null,
    val onHover: (() -> Unit)? = null,
    val onHoverExit: (() -> Unit)? = null,
    val expandedContent: (@Composable () -> Unit)? = null,
)

/** A fixed-width table header label, matching the body text style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerHeaderCell(
    text: String,
    width: Dp,
    tooltip: String? = null,
) {
    val content: @Composable () -> Unit = {
        Text(
            text = text,
            color = TextTertiary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = width),
        )
    }
    if (tooltip == null) {
        content()
    } else {
        val tooltipState = rememberTooltipState()
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { Text(tooltip) } },
            state = tooltipState,
        ) {
            content()
        }
    }
}

@Composable
fun PinnedLedgerTable(
    pinnedWidth: Dp,
    pinnedHeader: @Composable RowScope.() -> Unit,
    scrollHeader: @Composable RowScope.() -> Unit,
    rows: List<LedgerPinnedRow>,
    emptyContent: @Composable () -> Unit,
) {
    val horizontal = rememberScrollState()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.background(BrandCard),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .width(pinnedWidth)
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = pinnedHeader,
            )
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(horizontal)
                        .padding(end = 40.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = scrollHeader,
            )
        }

        HorizontalDivider(color = BrandBorder)

        if (rows.isEmpty()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                emptyContent()
            }
        } else {
            rows.forEach { row ->
                val rowModifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (row.onClick != null) Modifier.clickable { row.onClick() } else Modifier)
                        .then(
                            if (row.onHover != null) {
                                Modifier.pointerInput(row) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull() ?: continue
                                            if (!change.pressed) row.onHover()
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ).then(if (row.selected) Modifier.background(BrandAccent.copy(alpha = 0.12f)) else Modifier)
                        .then(if (row.hovered && !row.selected) Modifier.background(BrandAccent.copy(alpha = 0.06f)) else Modifier)
                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .width(pinnedWidth)
                                .padding(start = 12.dp, top = 7.dp, bottom = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = row.pinned,
                    )
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .horizontalScroll(horizontal)
                                .padding(end = 40.dp, top = 7.dp, bottom = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = row.scroll,
                    )
                }
                HorizontalDivider(color = BrandBorder.copy(alpha = 0.3f))
                if (row.selected && row.expandedContent != null) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(BrandCard.copy(alpha = 0.5f))
                                .padding(12.dp),
                    ) {
                        row.expandedContent()
                    }
                    HorizontalDivider(color = BrandBorder.copy(alpha = 0.3f))
                }
            }
        }
    }
}
