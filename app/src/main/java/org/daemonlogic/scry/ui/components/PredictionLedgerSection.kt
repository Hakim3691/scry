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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.daemonlogic.scry.core.Formatters
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandBullish
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.BrandNeural
import org.daemonlogic.scry.ui.theme.BrandSurface
import org.daemonlogic.scry.ui.theme.GreenGlow
import org.daemonlogic.scry.ui.theme.RedGlow
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * PRICE PREDICTION card: header, horizon filter, tactical/strategic captions and
 * the pinned ledger table with live countdowns and the SGD learning action.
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
    alignmentOf: ((PredictionEntity) -> org.daemonlogic.scry.domain.alignment.AlignedPrediction?)? = null,
    /** Alias for [alignmentOf]. */
    alignedOf: ((PredictionEntity) -> org.daemonlogic.scry.domain.alignment.AlignedPrediction?)? = null,
    emptyMessage: String = "No forecast rows match the active filter",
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

    val filteredSettled = filteredList.filter { it.settled }
    val filteredHit = filteredList.count { it.settled && it.inCone == true }
    val hitRateText =
        if (filteredSettled.isEmpty()) {
            "Hit: -- (0/0)"
        } else {
            val rate = (filteredHit.toDouble() / filteredSettled.size) * 100.0
            "Hit: ${String.format(Locale.US, "%.1f", rate)}% ($filteredHit/${filteredSettled.size})"
        }
    val hitRateColor =
        if (filteredSettled.isEmpty()) {
            TextTertiary
        } else if (
            (filteredHit.toDouble() / filteredSettled.size) >= 0.6
        ) {
            BrandBullish
        } else {
            BrandAmber
        }

    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000)
            currentTime = System.currentTimeMillis()
        }
    }
    val syncedNow = currentTime + clockOffsetMs

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BrandSurface)
                .border(1.dp, BrandBorder, RoundedCornerShape(10.dp)),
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

        HorizontalDivider(color = BrandBorder)

        // Horizon Filter row
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "HORIZON FILTER:",
                color = TextTertiary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("ALL", "1m", "5m", "15m", "30m", "1h").forEach { h ->
                    val isSelected = horizonFilter == h
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isSelected) BrandAccent.copy(alpha = 0.2f) else BrandCard)
                                .border(1.dp, if (isSelected) BrandAccent else BrandBorder, RoundedCornerShape(4.dp))
                                .clickable { onFilterChange(h) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = h,
                            color = if (isSelected) BrandAccent else TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = BrandBorder.copy(alpha = 0.6f))

        // Responsive table: ASSET and HORIZON stay pinned, the remaining columns
        // scroll together on one shared state, so no header is clipped at 360dp.
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val roundFmt = SimpleDateFormat("HH:mm", Locale.US)
        timeFmt.timeZone = TimeZone.getTimeZone("UTC")
        roundFmt.timeZone = TimeZone.getTimeZone("UTC")

        fun dayKey(ms: Long): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date(ms))
        }

        fun formatTargetTime(ms: Long): String {
            val includeDate = dayKey(ms) != dayKey(syncedNow)
            val sdf = SimpleDateFormat(if (includeDate) "MMM dd HH:mm:ss" else "HH:mm:ss", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date(ms))
        }
        val tableRows =
            visibleList.map { item ->
                val diff = max(0L, item.targetTimestamp - syncedNow)
                val m = (diff / 60000).toString().padStart(2, '0')
                val s = ((diff % 60000) / 1000).toString().padStart(2, '0')
                LedgerPinnedRow(
                    pinned = {
                        Text(
                            text = item.symbol.replace("USDT", ""),
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(60.dp),
                        )
                        Text(
                            text = item.horizonLabel,
                            color = BrandNeural,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(65.dp),
                        )
                    },
                    scroll = {
                        Text(
                            text = if (item.targetTimestamp > 0L) formatTargetTime(item.targetTimestamp) else "--",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(75.dp),
                        )
                        Text(
                            text = Formatters.formatPrice5Dec(item.predictedPrice),
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(75.dp),
                        )
                        Text(
                            text = item.realizedPrice?.let { Formatters.formatPrice5Dec(it) } ?: "--",
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(75.dp),
                        )
                        val devText =
                            if (item.settled && item.errorPct != null) {
                                val sign = if (item.errorPct >= 0) "+" else ""
                                "$sign${String.format(Locale.US, "%.2f", item.errorPct)}%"
                            } else {
                                "--"
                            }
                        val devColor = if (item.settled && (item.errorPct ?: 0.0) >= 0) BrandBullish else BrandBearish
                        Text(
                            text = devText,
                            color = devColor,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(85.dp),
                        )
                        Box(modifier = Modifier.width(90.dp)) {
                            if (item.settled) {
                                val hit = item.inCone == true
                                Box(
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (hit) GreenGlow else RedGlow)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (hit) "\u2713 In Cone" else "\u2717 Breach",
                                        color = if (hit) BrandBullish else BrandBearish,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            } else {
                                val countdown = if (diff == 0L) "Validating..." else "In $m:$s"
                                // Explicit round window on pending rows (e.g. 20:35–20:40).
                                val roundStartMs = item.targetTimestamp - item.minutes * 60_000L
                                val windowFmt =
                                    if (dayKey(item.targetTimestamp) != dayKey(syncedNow)) {
                                        SimpleDateFormat("MMM dd HH:mm", Locale.US)
                                    } else {
                                        roundFmt
                                    }
                                windowFmt.timeZone = TimeZone.getTimeZone("UTC")
                                val roundWindow = "${windowFmt.format(Date(roundStartMs))}\u2013${windowFmt.format(Date(item.targetTimestamp))}"
                                Column {
                                    Text(
                                        text = countdown,
                                        color = BrandAmber,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = roundWindow,
                                        color = TextTertiary,
                                        fontSize = 8.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        Text(
                            text = String.format(Locale.US, "%.2f", item.pUp),
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(55.dp),
                        )
                        Text(
                            text = String.format(Locale.US, "%.2f", item.pDown),
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(55.dp),
                        )
                        // Modelled YES ask baseline (risk-neutral 0.50 + half-spread), not a venue quote.
                        Text(
                            text = item.marketYesAskPrice?.let { String.format(Locale.US, "%.4f", it) } ?: "--",
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(70.dp),
                        )
                        Text(
                            text = String.format(Locale.US, "%.4f", item.netEdge),
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(60.dp),
                        )
                        val alignedBasis = basisOf(item)
                        val alignment = (alignmentOf ?: alignedOf)?.invoke(item)
                        val stale = alignment?.isBasisStale == true
                        val none = alignment?.oracleSource == org.daemonlogic.scry.domain.alignment.OracleSource.NONE || alignedBasis == null
                        val badgeText =
                            if (none && alignedBasis == null) {
                                "NONE"
                            } else if (stale) {
                                "stale"
                            } else {
                                null
                            }
                        Box(modifier = Modifier.width(70.dp)) {
                            Text(
                                text = alignedBasis?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A",
                                color = if (alignedBasis == null) BrandAmber else TextSecondary,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                            if (badgeText != null) {
                                Text(
                                    text = badgeText,
                                    color = BrandAmber,
                                    fontSize = 7.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.align(Alignment.TopEnd),
                                )
                            }
                        }
                        Text(
                            text = item.brierContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--",
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(65.dp),
                        )
                        Text(
                            text = item.logLossContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--",
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(65.dp),
                        )
                        Text(
                            text = if (item.gateReason.isBlank()) "--" else item.gateReason,
                            color = TextSecondary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(80.dp),
                        )
                        Text(
                            text = item.learningAction,
                            color = TextTertiary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(130.dp),
                        )
                    },
                    selected = item.id == effectiveSelectedPredictionId,
                    expandedContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(text = "Target: ${if (item.targetTimestamp > 0L) item.targetTimestamp else "--"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Predicted: ${Formatters.formatPrice5Dec(item.predictedPrice)}", color = TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Realized: ${item.realizedPrice?.let { Formatters.formatPrice5Dec(it) } ?: "--"}", color = TextPrimary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Deviation: ${item.errorPct?.let { String.format(Locale.US, "%.2f", it) } ?: "--"}%", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Cone: ${if (item.inCone == true) "In cone" else "Breach"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Up prob: ${String.format(Locale.US, "%.2f", item.pUp)}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(text = "Down prob: ${String.format(Locale.US, "%.2f", item.pDown)}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Yes ask: ${item.marketYesAskPrice?.let { String.format(Locale.US, "%.4f", it) } ?: "--"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Net edge: ${String.format(Locale.US, "%.4f", item.netEdge)}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Oracle basis: ${item.oracleBasisOffsetUsd?.let { String.format(Locale.US, "%.5f", it) } ?: "N/A"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Brier: ${item.brierContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                Text(text = "Log loss: ${item.logLossContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--"}", color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    },
                    hovered = item.id == effectiveHoveredPredictionId,
                    onClick = { selectPrediction(if (item.id == effectiveSelectedPredictionId) null else item.id) },
                    onHover = { hoverPrediction(item.id) },
                )
            }

        PinnedLedgerTable(
            pinnedWidth = 153.dp,
            pinnedHeader = {
                LedgerHeaderCell("ASSET", 60.dp, "Base cryptocurrency symbol for this prediction row.")
                LedgerHeaderCell("HORIZON", 65.dp, "Forecast timeframe from creation to target expiry (1m, 5m, 15m, 30m, 1h).")
            },
            scrollHeader = {
                LedgerHeaderCell("TARGET TIME", 75.dp, "Scheduled settlement/expiration timestamp for this prediction.")
                LedgerHeaderCell("PREDICTED", 75.dp, "Model-forecasted price at the target expiration time.")
                LedgerHeaderCell("REALIZED", 75.dp, "Actual Spot price recorded at settlement (-- while pending).")
                LedgerHeaderCell("DEVIATION", 85.dp, "Percentage difference between predicted and realized price.")
                LedgerHeaderCell("CONE STATUS", 90.dp, "Countdown/validation state while pending, or whether the realized price stayed within the forecast cone.")
                LedgerHeaderCell("Up Prob", 55.dp, "Model probability of an upward move.")
                LedgerHeaderCell("Down Prob", 55.dp, "Model probability of a downward move.")
                LedgerHeaderCell("Yes Ask", 70.dp, "Market ask price for the 'Yes' contract.")
                LedgerHeaderCell("Net Edge", 60.dp, "Expected edge after fees and costs.")
                LedgerHeaderCell("Oracle Basis", 70.dp, "Spot minus oracle reference in USD (spot - oracleReference; N/A if unavailable).")
                LedgerHeaderCell("Brier Score", 65.dp, "Calibration error contribution for this prediction (lower is better).")
                LedgerHeaderCell("Log Loss", 65.dp, "Logarithmic loss contribution for this prediction (lower is better).")
                LedgerHeaderCell("Trade Gate", 80.dp, "Execution filter result (TRADE, WIDE CONE, NO TRADE).")
                LedgerHeaderCell("SGD LEARNING ACTION", 130.dp, "Online learning update status applied after settlement (Pending Settlement until resolved).")
            },
            rows = tableRows,
            emptyContent = {
                Text(
                    text =
                        if (filteredList.isEmpty()) {
                            emptyMessage
                        } else {
                            "No pending predictions for this filter. $settledCount settled row(s) hidden \u2014 SHOW ALL to review them."
                        },
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.testTag("price_ledger_empty"),
                )
            },
        )
    }
}
