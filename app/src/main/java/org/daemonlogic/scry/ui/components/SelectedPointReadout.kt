package org.daemonlogic.scry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.alignment.OracleSource
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.domain.resolveDisplayNetEdge
import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.domain.resolveSettlementAnchor
import org.daemonlogic.scry.domain.validMarketOddsOrNull
import org.daemonlogic.scry.ui.theme.BrandAccent
import org.daemonlogic.scry.ui.theme.BrandAmber
import org.daemonlogic.scry.ui.theme.BrandBearish
import org.daemonlogic.scry.ui.theme.BrandBorder
import org.daemonlogic.scry.ui.theme.BrandCard
import org.daemonlogic.scry.ui.theme.SpaceMono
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

/**
 * Round Snapshot readout for the selected chart point or prediction row.
 *
 * Three scannable bands (Outcome, Prices, Market & Model Quality) separated by
 * subtle hairline dividers. Times use the device's local time zone.
 */
@Composable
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
    /** Explicit row provenance badge, for example `Locked: 20:40` or `Live: 20:50`. */
    rowBindingLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    if (prediction == null) return
    val values = resolveReadoutValues(prediction, aligned, settlementSnapshot, isHistoricalLocked)
    val priceToBeat = values.priceToBeat
    val targetTimestamp = values.settlementTimestamp
    val distance = OverlayGeometry.distanceToTarget(spotPrice, priceToBeat ?: prediction.basePrice)
    val settlement =
        if (values.settled) {
            if (values.inCone == true) "Settled (hit)" else "Settled (miss)"
        } else {
            "Awaiting result"
        }
    val effectiveStale = !isHistoricalLocked && (aligned?.isBasisStale == true || isBasisStale)
    val (effectiveMarketUpProb, effectiveMarketDownProb) =
        resolveMarketOdds(
            isHistoricalLocked = isHistoricalLocked,
            settlementSnapshot = settlementSnapshot,
            marketImpliedUpProb = marketImpliedUpProb,
            marketImpliedDownProb = marketImpliedDownProb,
        )
    val marketDegraded = !isHistoricalLocked && !marketConnected && !marketStatus.isNullOrBlank()
    val statusLabel = marketStatusLabel(marketStatus)
    val marketHint =
        when {
            isHistoricalLocked ->
                "Market odds frozen from the selected settled round."
            marketConnected -> "Live Predict.fun market odds."
            marketDegraded && effectiveMarketUpProb != null ->
                "Market odds are not live (Market: $statusLabel). ${marketStatusDetail(marketStatus)}"
            marketDegraded ->
                "Market odds unavailable (Market: $statusLabel). ${marketStatusDetail(marketStatus)}"
            effectiveMarketUpProb != null -> "Last recorded market odds for this round."
            else -> "No market odds available for this round."
        }
    val marketLabel =
        if (marketDegraded && effectiveMarketUpProb != null) "Market Up / Down (last known)" else "Market Up / Down"
    val marketValueColor =
        when {
            effectiveMarketUpProb == null -> TextTertiary
            marketDegraded -> BrandAmber
            else -> BrandAccent
        }
    val basisValue = values.basisOffset
    val staleness =
        if (effectiveStale) {
            "stale"
        } else if (isHistoricalLocked) {
            "frozen"
        } else {
            "fresh"
        }
    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    val provenanceNote =
        if (values.provenance == ReadoutProvenance.SNAPSHOT) "Source: locked snapshot." else "Source: live row."
    val anchorDetail = resolveSettlementAnchor(prediction).detail

    // Merged prediction details with explicit snapshot/row provenance.
    val predicted = values.predictedPrice?.let { String.format(Locale.US, "$%.2f", it) } ?: "--"
    val realized = values.realizedPrice?.let { String.format(Locale.US, "$%.2f", it) } ?: "--"
    val errorPct = values.errorPct
    val deviationText =
        if (values.settled && errorPct != null) {
            val sign = if (errorPct >= 0) "+" else ""
            "$sign${String.format(Locale.US, "%.2f", errorPct)}%"
        } else {
            "--%"
        }
    val coneText =
        when {
            !values.settled -> "Awaiting result"
            values.inCone == true -> "Inside range"
            else -> "Outside range"
        }
    val stale = !isHistoricalLocked && aligned?.isBasisStale == true
    val badgeBasis = basisValue ?: prediction.oracleBasisOffsetUsd
    val none = badgeBasis == null || (!isHistoricalLocked && aligned?.oracleSource == OracleSource.NONE)
    val badgeText =
        if (none && badgeBasis == null) {
            "No basis"
        } else if (stale) {
            "stale"
        } else {
            null
        }
    val coneValue =
        "$deviationText \u00b7 $coneText" + (badgeText?.let { " \u00b7 $it" } ?: "")
    val coneColor =
        when {
            !values.settled -> BrandAmber
            values.inCone == true -> BrandAccent
            else -> BrandBearish
        }
    val yesAsk = values.marketYesAskPrice.validMarketOddsOrNull()
    val (boundUp, boundDown) = resolveObservedMarketOdds(values.marketYesAskPrice, values.marketDownAskPrice)
    val displayedNetEdge2 = resolveDisplayNetEdge(values.netEdge, boundUp, boundDown)
    val yesAskText = yesAsk?.let { String.format(Locale.US, "%.4f", it) } ?: "--"
    val netEdgeText = displayedNetEdge2?.let { String.format(Locale.US, "%+.4f", it) } ?: "--"
    val brier = values.brierContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--"
    val logLoss = values.logLossContribution?.let { String.format(Locale.US, "%.4f", it) } ?: "--"
    val timestampText = if (targetTimestamp > 0L) timeFmt.format(Date(targetTimestamp)) else "--"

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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Round Snapshot: ${org.daemonlogic.scry.domain.baseAssetSymbol(prediction.symbol)} ${prediction.horizonId}",
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = SpaceMono, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
                )
                if (rowBindingLabel != null) {
                    Text(
                        text = rowBindingLabel,
                        color = if (isHistoricalLocked) BrandAmber else BrandAccent,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = timestampText,
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            )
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
                        value = settlement,
                        color =
                            when {
                                !values.settled -> BrandAmber
                                values.inCone == true -> BrandAccent
                                else -> BrandBearish
                            },
                        hint = "Pending until the round closes, then hit or miss. $provenanceNote",
                    ),
                modifier = Modifier.weight(1f),
            )
            ExpandedCell(
                label = "Deviation / Range",
                value = coneValue,
                color = coneColor,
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
                        value = priceToBeat?.let { String.format(Locale.US, "$%.2f", it) } ?: "--",
                        color = BrandAmber,
                        hint = "Target price the live price must beat at the round close. $anchorDetail. $provenanceNote",
                    ),
                modifier = Modifier.weight(1f),
            )
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Distance to Target",
                        value = distance?.let { String.format(Locale.US, "%+.2f", it) } ?: "--",
                        color =
                            when {
                                distance == null -> TextTertiary
                                distance >= 0.0 -> BrandAccent
                                else -> BrandBearish
                            },
                        hint = "How far the live Spot price must move to reach the price to beat.",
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
                value = "$predicted / $realized",
                color = TextPrimary,
                modifier = Modifier.weight(1f),
                // Provenance note is also in the tooltips above and below.
            )
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = "Basis Offset",
                        value = basisValue?.let { String.format(Locale.US, "%.5f", it) } ?: "--",
                        color = if (effectiveStale) BrandAmber else TextPrimary,
                        hint = "Spot minus the oracle reference price, in USD. It shows how far Spot sits from the oracle feed. Source: $oracleSourceLabel, $staleness. $provenanceNote",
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
            ReadoutValue(
                cell =
                    ReadoutCell(
                        label = marketLabel,
                        value =
                            effectiveMarketUpProb?.let { upProb ->
                                val downPercent = effectiveMarketDownProb?.let { it * 100.0 }
                                if (downPercent != null) {
                                    String.format(
                                        Locale.US,
                                        "%.2f%% / %.2f%%",
                                        upProb * 100.0,
                                        downPercent,
                                    )
                                } else {
                                    String.format(Locale.US, "%.2f%% / --", upProb * 100.0)
                                }
                            } ?: "-- / --",
                        color = marketValueColor,
                        hint = marketHint,
                    ),
                modifier = Modifier.weight(1f),
            )
            ExpandedCell(
                label = "Recorded Ask / Net Edge",
                value = "$yesAskText / $netEdgeText",
                color = BrandAccent,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpandedCell(
                label = "Brier / Log Loss",
                value = "$brier / $logLoss",
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.weight(1f))
        }
    }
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

// ... rest functions unchanged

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
        Text(
            text = cell.value,
            color = cell.color,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SpaceMono, fontFeatureSettings = "tnum"),
            maxLines = 1,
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
