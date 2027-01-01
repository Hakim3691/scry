package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.alignment.OracleSource
import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.ui.model.SnapshotPill
import org.daemonlogic.scry.ui.model.SnapshotPillInput
import org.daemonlogic.scry.ui.model.SnapshotPillMapper
import org.daemonlogic.scry.ui.model.SnapshotPillTone
import org.daemonlogic.scry.ui.model.SnapshotPillUiState
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.SpaceMono
import org.daemonlogic.scry.ui.theme.SurfaceContainerTone
import org.daemonlogic.scry.ui.theme.TextPrimary
import org.daemonlogic.scry.ui.theme.TextSecondary
import org.daemonlogic.scry.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where each readout value came from: the frozen snapshot or the live row. */
enum class ReadoutProvenance {
    SNAPSHOT,
    ROW,
}

/** Resolved readout values with explicit snapshot/row provenance. */
data class ReadoutValues(
    val predictedPrice: Double?,
    val realizedPrice: Double?,
    val errorPct: Double?,
    val inCone: Boolean?,
    val brierContribution: Double?,
    val logLossContribution: Double?,
    val marketYesAskPrice: Double?,
    val marketDownAskPrice: Double?,
    val netEdge: Double?,
    val basisOffset: Double?,
    val priceToBeat: Double?,
    val settlementTimestamp: Long,
    val settled: Boolean,
    val provenance: ReadoutProvenance,
)

/**
 * Resolves every snapshot-bound value once. When historical lock is active the frozen
 * snapshot is authoritative for all listed fields; mutable row fields are never blended
 * into a locked readout.
 */
fun resolveReadoutValues(
    prediction: PredictionEntity,
    aligned: AlignedPrediction?,
    settlementSnapshot: SettlementSnapshot?,
    isHistoricalLocked: Boolean,
): ReadoutValues {
    val snapshot = settlementSnapshot.takeIf { isHistoricalLocked && it != null }
    return if (snapshot != null) {
        ReadoutValues(
            predictedPrice = snapshot.predictedPrice,
            realizedPrice = snapshot.realizedPrice,
            errorPct = snapshot.errorPct,
            inCone = snapshot.inCone,
            brierContribution = snapshot.brierContribution ?: snapshot.brier,
            logLossContribution = snapshot.logLossContribution ?: snapshot.logLoss,
            marketYesAskPrice = snapshot.marketYesAskPrice ?: snapshot.marketUpOdds,
            marketDownAskPrice = snapshot.marketDownAskPrice ?: snapshot.marketDownOdds,
            netEdge = snapshot.netEdge,
            basisOffset = snapshot.oracleBasisOffsetUsd ?: snapshot.basisOffset,
            priceToBeat = resolveReadoutPriceToBeat(prediction, snapshot, true),
            settlementTimestamp = resolveReadoutTimestamp(prediction, snapshot, true),
            settled = snapshot.settled,
            provenance = ReadoutProvenance.SNAPSHOT,
        )
    } else {
        ReadoutValues(
            predictedPrice = prediction.predictedPrice,
            realizedPrice = prediction.realizedPrice,
            errorPct = prediction.errorPct,
            inCone = prediction.inCone,
            brierContribution = prediction.brierContribution,
            logLossContribution = prediction.logLossContribution,
            marketYesAskPrice = prediction.marketYesAskPrice,
            marketDownAskPrice = prediction.marketDownAskPrice,
            netEdge = prediction.netEdge,
            basisOffset = aligned?.oracleBasisOffsetUsd,
            priceToBeat = resolveReadoutPriceToBeat(prediction, null, false),
            settlementTimestamp = resolveReadoutTimestamp(prediction, null, false),
            settled = prediction.settled,
            provenance = ReadoutProvenance.ROW,
        )
    }
}

/** Single header badge with one timestamp: `[LIVE] HH:mm:ss` or `[LOCKED] HH:mm:ss`. */
fun formatReadoutHeaderBadge(
    targetTimestamp: Long,
    isHistoricalLocked: Boolean,
): String {
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    val timestampText = if (targetTimestamp > 0L) timeFmt.format(Date(targetTimestamp)) else "--"
    val badgeState = if (isHistoricalLocked) "LOCKED" else "LIVE"
    return "[$badgeState] $timestampText"
}

/** Compact stale/NONE suffix used by the Deviation / Range cell. */
fun resolveReadoutBadgeText(
    prediction: PredictionEntity,
    aligned: AlignedPrediction?,
    isHistoricalLocked: Boolean,
    basisValue: Double?,
): String? {
    val stale = !isHistoricalLocked && aligned?.isBasisStale == true
    val badgeBasis = basisValue ?: prediction.oracleBasisOffsetUsd
    val none = badgeBasis == null || (!isHistoricalLocked && aligned?.oracleSource == OracleSource.NONE)
    return when {
        badgeBasis == null -> "No basis"
        stale -> "stale"
        else -> null
    }
}

/** Human-readable basis staleness for tooltips. */
fun resolveReadoutStaleness(
    effectiveStale: Boolean,
    isHistoricalLocked: Boolean,
): String =
    when {
        effectiveStale -> "stale"
        isHistoricalLocked -> "frozen"
        else -> "fresh"
    }

/**
 * Round Snapshot readout rendered from the immutable presentation projection.
 *
 * Three scannable bands (Outcome, Prices, Market & Model Quality) separated by
 * subtle hairline dividers. Times use the device's local time zone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectedPointReadout(
    state: SnapshotPillUiState,
    modifier: Modifier = Modifier,
) {
    if (!state.visible) return
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(BrandCard, RoundedCornerShape(16.dp))
                .border(1.dp, BrandBorder, RoundedCornerShape(16.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = state.title,
                color = TextPrimary,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = state.headerBadge,
                color = if (state.isLocked) BrandAmber else BrandAccent,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }

        if (state.pills.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.pills.forEach { pill -> SnapshotPillChip(pill) }
            }
        }

        HorizontalDivider(color = BrandBorder.copy(alpha = 0.6f))

        // Band 1 - Outcome
        BandLabel("OUTCOME")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Settlement Status",
                        value = state.settlementStatusText,
                        color = state.settlementTone.color(),
                        hint = state.settlementHint,
                    ),
                modifier = Modifier.weight(1f),
            )
            ExpandedCell(
                label = "Deviation / Range",
                value = state.deviationRangeText,
                color = state.deviationRangeTone.color(),
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider(color = BrandBorder.copy(alpha = 0.4f))

        // Band 2 - Prices
        BandLabel("PRICES")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Price to Beat",
                        value = state.priceToBeatText,
                        color = BrandAmber,
                        hint = state.priceToBeatHint,
                    ),
                modifier = Modifier.weight(1f),
            )
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Distance to Target",
                        value = state.distanceToTargetText,
                        color = state.distanceTone.color(),
                        hint = state.distanceHint,
                    ),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpandedCell(
                label = "Predicted / Realized",
                value = state.predictedRealizedText,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Basis Offset",
                        value = state.basisOffsetText,
                        color = state.basisTone.color(),
                        hint = state.basisHint,
                    ),
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider(color = BrandBorder.copy(alpha = 0.4f))

        // Band 3 - Market & Model Quality
        BandLabel("MARKET & MODEL QUALITY")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpandedCell(
                label = "Recorded Ask / Net Edge",
                value = state.recordedAskNetEdgeText,
                color = BrandAccent,
                modifier = Modifier.weight(1f),
            )
            ExpandedCell(
                label = "Brier / Log Loss",
                value = state.brierLogLossText,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpandedCell(
                label = "Signal Tier / Sample",
                value = state.signalTierSampleText,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Compatibility overload for callers that still pass raw readout values. It builds
 * the same immutable projection through the pure [SnapshotPillMapper].
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun SelectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    isBasisStale: Boolean = false,
    isHistoricalLocked: Boolean = false,
    settlementSnapshot: SettlementSnapshot? = null,
    marketStatus: String? = null,
    marketConnected: Boolean = false,
    rowBindingLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val state =
        remember(
            prediction,
            aligned,
            spotPrice,
            oracleSourceLabel,
            marketImpliedUpProb,
            marketImpliedDownProb,
            isBasisStale,
            isHistoricalLocked,
            settlementSnapshot,
            marketStatus,
            marketConnected,
        ) {
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = prediction,
                    aligned = aligned,
                    spotPrice = spotPrice,
                    oracleSourceLabel = oracleSourceLabel,
                    marketImpliedUpProb = marketImpliedUpProb,
                    marketImpliedDownProb = marketImpliedDownProb,
                    isBasisStale = isBasisStale,
                    isHistoricalLocked = isHistoricalLocked,
                    settlementSnapshot = settlementSnapshot,
                    marketStatus = marketStatus,
                    marketConnected = marketConnected,
                    rowBindingLabel = rowBindingLabel,
                ),
            )
        }
    SelectedPointReadout(state = state, modifier = modifier)
}

@Composable
private fun SnapshotPillChip(pill: SnapshotPill) {
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier =
            Modifier
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(SurfaceContainerTone)
                .border(1.dp, BrandBorder, shape)
                .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            text = pill.text,
            color = pill.tone.color(),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun SnapshotPillTone.color(): Color =
    when (this) {
        SnapshotPillTone.POSITIVE -> BrandAccent
        SnapshotPillTone.NEGATIVE -> BrandBearish
        SnapshotPillTone.WARNING -> BrandAmber
        SnapshotPillTone.MUTED -> TextTertiary
        SnapshotPillTone.NEUTRAL -> TextPrimary
    }

@Composable
private fun BandLabel(text: String) {
    Text(
        text = text,
        color = TextTertiary,
        style =
            MaterialTheme.typography.labelSmall.copy(
                fontFamily = SpaceMono,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            ),
    )
}

private data class ReadoutCell(
    val label: String,
    val value: String,
    val hint: String,
    val color: Color = TextPrimary,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadoutValue(
    cell: ReadoutCell,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = cell.label,
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
            if (cell.hint.isNotBlank()) {
                val tooltipState = rememberTooltipState()
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text(cell.hint) } },
                    state = tooltipState,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = cell.label,
                        tint = TextSecondary,
                        modifier = Modifier.padding(start = 4.dp).size(12.dp),
                    )
                }
            }
        }
        Text(
            text = cell.value,
            color = cell.color,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 2,
        )
    }
}

fun resolveCrosshairPrediction(
    rows: List<PredictionEntity>,
    activeStripRow: PredictionEntity?,
    selectedId: String?,
    isHistoricalLocked: Boolean,
): PredictionEntity? {
    if (isHistoricalLocked && selectedId != null) {
        rows.firstOrNull { it.id == selectedId }?.let { return it }
    }
    return activeStripRow ?: rows.firstOrNull()
}

fun resolveReadoutPriceToBeat(
    prediction: PredictionEntity,
    settlementSnapshot: SettlementSnapshot?,
    isHistoricalLocked: Boolean,
): Double? {
    val snapshotPrice = settlementSnapshot?.priceToBeat?.takeIf { it.isFinite() && it > 0.0 }
    val venuePrice = prediction.venuePriceToBeat?.takeIf { it.isFinite() && it > 0.0 }
    if (isHistoricalLocked) return snapshotPrice ?: venuePrice ?: prediction.basePrice
    return venuePrice ?: prediction.basePrice
}

fun resolveReadoutTimestamp(
    prediction: PredictionEntity,
    settlementSnapshot: SettlementSnapshot?,
    isHistoricalLocked: Boolean,
): Long {
    val raw =
        if (isHistoricalLocked) {
            settlementSnapshot?.settlementTimestamp?.takeIf { it > 0L } ?: prediction.targetTimestamp
        } else {
            prediction.targetTimestamp
        }
    // Zero or negative timestamps render `--`, never epoch 0 in device local time.
    return raw.takeIf { it > 0L } ?: 0L
}

fun resolveMarketOdds(
    isHistoricalLocked: Boolean,
    settlementSnapshot: SettlementSnapshot?,
    marketImpliedUpProb: Double?,
    marketImpliedDownProb: Double?,
): Pair<Double?, Double?> =
    if (isHistoricalLocked) {
        val snapshot = settlementSnapshot
        val snapshotUp =
            snapshot?.marketImpliedUpProb
                ?: snapshot?.marketYesAskPrice
                ?: snapshot?.marketUpOdds
        val snapshotDown =
            snapshot?.marketImpliedDownProb
                ?: snapshot?.marketDownOdds
                ?: snapshot?.marketYesAskPrice?.let { 1.0 - it }
        resolveObservedMarketOdds(snapshotUp, snapshotDown)
    } else {
        resolveObservedMarketOdds(marketImpliedUpProb, marketImpliedDownProb)
    }

@Composable
fun SelectedPointReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier = modifier)

@Composable
fun selectedPointReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier = modifier)

@Composable
fun CrosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier = modifier)

@Composable
fun crosshairReadout(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier = modifier)

@Composable
fun CrosshairReadoutCard(
    prediction: PredictionEntity?,
    aligned: AlignedPrediction?,
    spotPrice: Double,
    oracleSourceLabel: String = "NONE",
    marketImpliedUpProb: Double? = null,
    marketImpliedDownProb: Double? = null,
    modifier: Modifier = Modifier,
) = SelectedPointReadout(prediction, aligned, spotPrice, oracleSourceLabel, marketImpliedUpProb, marketImpliedDownProb, false, false, null, modifier = modifier)
