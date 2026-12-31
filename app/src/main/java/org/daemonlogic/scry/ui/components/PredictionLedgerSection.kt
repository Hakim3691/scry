package org.daemonlogic.scry.ui.components

/**
 * The audit ledger of every prediction the app has made.
 *
 * Each row keeps the forecast as issued, so it can later be compared with what
 * really happened. Nothing is edited after the fact.
 *
 * Ported from AlphaPulse (§21 Prediction Audit Ledger, §38 Export System).
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.ui.model.UI_HORIZON_CHIPS
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.OnPrimaryContainerTone
import org.daemonlogic.scry.ui.theme.PrimaryContainerTone
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerTone
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * PRICE PREDICTION card: header, horizon chips and the five-column ledger table
 * with live countdowns, inline row expansion and the SGD learning action.
 *
 * [rows] are already scoped to the selected coin and to [horizonFilter].
 */
@Composable
fun PredictionLedgerSection(
    horizonFilter: String,
    onFilterChange: (String) -> Unit,
    onClearClick: () -> Unit,
    onExportClick: () -> Unit,
    rows: List<PredictionEntity>,
    clockOffsetMs: Long = 0L,
    /** Per-row aligned basis; defaults to the stored (non-null) entity basis. */
    basisOf: (PredictionEntity) -> Double? = { it.oracleBasisOffsetUsd },
    /** Per-row aligned prediction output (stale/source metadata). */
    alignmentOf: ((PredictionEntity) -> AlignedPrediction?)? = null,
    /** Alias for [alignmentOf]. */
    alignedOf: ((PredictionEntity) -> AlignedPrediction?)? = null,
    emptyMessage: String = "No forecasts match this time range",
    showSettled: Boolean = false,
    onToggleSettled: ((Boolean) -> Unit)? = null,
    selectedPredictionId: String? = null,
    onPredictionSelected: ((String?) -> Unit)? = null,
    selectedRowId: String? = null,
    onRowSelected: ((String?) -> Unit)? = null,
    hoveredPredictionId: String? = null,
    onPredictionHovered: ((String?) -> Unit)? = null,
    onRowHovered: ((String?) -> Unit)? = null,
) {
    var internalShowSettled by remember { mutableStateOf(false) }
    val effectiveShowSettled = onToggleSettled?.let { showSettled } ?: internalShowSettled
    val toggleSettled: () -> Unit = {
        if (onToggleSettled != null) {
            onToggleSettled(!effectiveShowSettled)
        } else {
            internalShowSettled = !internalShowSettled
        }
    }

    val filteredList = rows
    val effectiveSelectedPredictionId = selectedPredictionId ?: selectedRowId
    val effectiveHoveredPredictionId = hoveredPredictionId
    val selectPrediction: (String?) -> Unit = { id ->
        onPredictionSelected?.invoke(id)
        onRowSelected?.invoke(id)
    }
    val hoverPrediction: (String?) -> Unit = { id ->
        onPredictionHovered?.invoke(id)
        onRowHovered?.invoke(id)
    }
    val pendingCount = filteredList.count { !it.settled }
    val settledCount = filteredList.count { it.settled }

    // The ledger is a working list: a settled row has already been graded, so it only
    // appears when the user asks for it.
    val visibleList = filteredList.filter { effectiveShowSettled || !it.settled }

    val filteredSettled = filteredList.filter { it.settled && (it.realizedPrice ?: 0.0) > 0.0 }
    val filteredHit = filteredList.count { it.settled && (it.realizedPrice ?: 0.0) > 0.0 && it.inCone == true }
    val hitRateText =
        if (filteredSettled.isEmpty()) {
            "Cone: -- (0/0)"
        } else {
            val rate = (filteredHit.toDouble() / filteredSettled.size) * 100.0
            "Cone: ${String.format(Locale.US, "%.1f", rate)}% ($filteredHit/${filteredSettled.size})"
        }
    val hitRateColor =
        if (filteredSettled.isEmpty()) {
            TextTertiary
        } else if (
            filteredSettled.isNotEmpty() && (filteredHit.toDouble() / filteredSettled.size) >= 0.6
        ) {
            BrandBullish
        } else {
            BrandAmber
        }

    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000)
            currentTime = maxOf(currentTime, System.currentTimeMillis())
        }
    }
    val syncedNow = currentTime + clockOffsetMs
    val roundFmt = SimpleDateFormat("HH:mm", Locale.US)
    val roundDateTimeFmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)

    // All times use the device's local time zone, so the ledger matches the phone clock.
    fun dayKey(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    fun formatTargetTime(ms: Long): String {
        val includeDate = dayKey(ms) != dayKey(syncedNow)
        return (if (includeDate) roundDateTimeFmt else roundFmt).format(Date(ms))
    }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(BrandCard)
                .border(1.dp, BrandBorder, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LedgerHeader(
            title = "PRICE PREDICTION",
            pendingCount = pendingCount,
            settledCount = settledCount,
            summary = hitRateText,
            summaryColor = hitRateColor,
            showSettled = effectiveShowSettled,
            onToggleSettled = toggleSettled,
            onClearClick = onClearClick,
        )

        // Horizon filter chips: active chip uses the design system primaryContainer.
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // UI-only filtering: 1m and 30m stay stored and engine-evaluated.
            UI_HORIZON_CHIPS.forEach { h ->
                val isSelected = horizonFilter == h
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier =
                        Modifier
                            .clip(shape)
                            .background(if (isSelected) PrimaryContainerTone else SurfaceContainerTone)
                            .border(1.dp, if (isSelected) PrimaryContainerTone else BrandBorder, shape)
                            .clickable { onFilterChange(h) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = h,
                        color = if (isSelected) OnPrimaryContainerTone else TextSecondary,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SpaceMono,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // Five-column table: Asset | Horizon | Target | Predicted | Realized.
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableHeaderCell("Asset", 0.9f)
                TableHeaderCell("Horizon", 0.8f)
                TableHeaderCell("Target", 0.9f)
                TableHeaderCell("Predicted", 1.2f)
                TableHeaderCell("Realized", 1.1f, alignEnd = true)
            }
            HorizontalDivider(color = BrandBorder.copy(alpha = 0.7f))

            if (visibleList.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text =
                            if (filteredList.isEmpty()) {
                                emptyMessage
                            } else {
                                "No pending predictions for this filter. $settledCount settled row(s) hidden \u2014 Show All to review them."
                            },
                        color = TextTertiary,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono),
                        modifier = Modifier.testTag("price_ledger_empty"),
                    )
                }
            } else {
                visibleList.forEach { item ->
                    val selected = item.id == effectiveSelectedPredictionId
                    val hovered = item.id == effectiveHoveredPredictionId
                    val alignment = (alignmentOf ?: alignedOf)?.invoke(item)
                    val alignedBasis = basisOf(item)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        when {
                                            selected -> BrandAccent.copy(alpha = 0.08f)
                                            hovered -> BrandAccent.copy(alpha = 0.04f)
                                            else -> Color.Transparent
                                        },
                                    ).then(
                                        if (onPredictionHovered != null || onRowHovered != null) {
                                            Modifier.pointerInput(item.id) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val change = event.changes.firstOrNull() ?: continue
                                                        if (!change.pressed) hoverPrediction(item.id)
                                                    }
                                                }
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ).clickable { selectPrediction(if (selected) null else item.id) }
                                    .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.symbol.replace("USDT", ""),
                                color = TextPrimary,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                modifier = Modifier.weight(0.9f),
                            )
                            Text(
                                text = item.horizonId,
                                color = BrandAccent,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = SpaceMono,
                                        fontFeatureSettings = "tnum",
                                    ),
                                maxLines = 1,
                                modifier = Modifier.weight(0.8f),
                            )
                            Text(
                                text = if (item.targetTimestamp > 0L) formatTargetTime(item.targetTimestamp) else "--",
                                color = TextSecondary,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = SpaceMono,
                                        fontFeatureSettings = "tnum",
                                    ),
                                maxLines = 1,
                                modifier = Modifier.weight(0.9f),
                            )
                            Text(
                                text = "$" + String.format(Locale.US, "%.2f", item.predictedPrice),
                                color = TextPrimary,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = SpaceMono,
                                        fontFeatureSettings = "tnum",
                                    ),
                                maxLines = 1,
                                modifier = Modifier.weight(1.2f),
                            )
                            val realizedText =
                                item.realizedPrice?.let { "$" + String.format(Locale.US, "%.2f", it) } ?: "--"
                            val realizedColor =
                                when {
                                    item.realizedPrice == null -> BrandAmber
                                    item.settled && item.inCone == true -> BrandAccent
                                    else -> TextPrimary
                                }
                            Text(
                                text = realizedText,
                                color = realizedColor,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = SpaceMono,
                                        fontFeatureSettings = "tnum",
                                    ),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                modifier = Modifier.weight(1.1f),
                            )
                        }
                        HorizontalDivider(color = BrandBorder.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.TableHeaderCell(
    text: String,
    weight: Float,
    alignEnd: Boolean = false,
) {
    Text(
        text = text,
        color = TextSecondary,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        maxLines = 1,
        modifier = Modifier.weight(weight),
    )
}

@Composable
fun ExpandedCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            text = value,
            color = color,
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontFamily = SpaceMono,
                    fontFeatureSettings = "tnum",
                ),
        )
    }
}
