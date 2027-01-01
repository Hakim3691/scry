package org.daemonlogic.scry.ui.model

import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.SettlementSnapshot
import org.daemonlogic.scry.domain.UpDownHitRate
import org.daemonlogic.scry.domain.alignment.AlignedPrediction
import org.daemonlogic.scry.domain.baseAssetSymbol
import org.daemonlogic.scry.domain.campaign.Thresholds
import org.daemonlogic.scry.domain.chart.OverlayGeometry
import org.daemonlogic.scry.domain.resolveDisplayNetEdge
import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.domain.resolveSettlementAnchor
import org.daemonlogic.scry.domain.validMarketOddsOrNull
import org.daemonlogic.scry.ui.components.ReadoutProvenance
import org.daemonlogic.scry.ui.components.formatReadoutHeaderBadge
import org.daemonlogic.scry.ui.components.resolveMarketOdds
import org.daemonlogic.scry.ui.components.resolveReadoutBadgeText
import org.daemonlogic.scry.ui.components.resolveReadoutPriceToBeat
import org.daemonlogic.scry.ui.components.resolveReadoutStaleness
import org.daemonlogic.scry.ui.components.resolveReadoutTimestamp
import org.daemonlogic.scry.ui.components.resolveReadoutValues
import java.util.Locale
import kotlin.math.abs

/** Visual tone for a rendered readout value. */
enum class SnapshotPillTone {
    NEUTRAL,
    POSITIVE,
    NEGATIVE,
    WARNING,
    MUTED,
}

/** One compact label/value pill in the Round Snapshot strip. */
data class SnapshotPill(
    val text: String,
    val tone: SnapshotPillTone = SnapshotPillTone.NEUTRAL,
)

/** Quality tiers for a directional or cone hit rate. */
enum class SignalTier(
    val label: String,
) {
    SUPERIOR("SUPERIOR"),
    SUPERIOR_LOW_N("SUPERIOR \u00b7 LOW N"),
    STRONG("STRONG"),
    MODERATE("MODERATE"),
    WEAK("WEAK"),
}

/**
 * Immutable presentation projection for the Round Snapshot / Settlement Pill card.
 *
 * Every text value is formatted by [SnapshotPillMapper], so the composable only lays
 * out the state and never does grading or odds math.
 */
data class SnapshotPillUiState(
    val visible: Boolean = false,
    val title: String = "Round Snapshot",
    val headerBadge: String = "[LIVE] --",
    val isLocked: Boolean = false,
    val pills: List<SnapshotPill> = emptyList(),
    val settlementStatusText: String = "Awaiting result",
    val settlementTone: SnapshotPillTone = SnapshotPillTone.WARNING,
    val deviationRangeText: String = "--% \u00b7 Awaiting result",
    val deviationRangeTone: SnapshotPillTone = SnapshotPillTone.WARNING,
    val priceToBeatText: String = "--",
    val distanceToTargetText: String = "--",
    val distanceTone: SnapshotPillTone = SnapshotPillTone.MUTED,
    val predictedRealizedText: String = "-- / --",
    val basisOffsetText: String = "--",
    val basisTone: SnapshotPillTone = SnapshotPillTone.NEUTRAL,
    val recordedAskNetEdgeText: String = "-- / --",
    val brierLogLossText: String = "-- / --",
    val signalTierSampleText: String = "--",
    val settlementHint: String = "",
    val priceToBeatHint: String = "",
    val distanceHint: String = "How far the live Spot price must move to reach the price to beat.",
    val basisHint: String = "",
)

/** Raw inputs for [SnapshotPillMapper]. No UI or IO state belongs here. */
data class SnapshotPillInput(
    val prediction: PredictionEntity? = null,
    val aligned: AlignedPrediction? = null,
    val spotPrice: Double = 0.0,
    val oracleSourceLabel: String = "NONE",
    val marketImpliedUpProb: Double? = null,
    val marketImpliedDownProb: Double? = null,
    val isBasisStale: Boolean = false,
    val isHistoricalLocked: Boolean = false,
    val settlementSnapshot: SettlementSnapshot? = null,
    val marketStatus: String? = null,
    val marketConnected: Boolean = false,
    val scopedRows: List<PredictionEntity> = emptyList(),
    val activeHorizon: String? = null,
    val rowBindingLabel: String? = null,
)

/**
 * Pure mapper from Scry's existing grading, venue and alignment data to the Round
 * Snapshot presentation state.
 */
object SnapshotPillMapper {
    fun map(input: SnapshotPillInput): SnapshotPillUiState {
        val prediction = input.prediction ?: return SnapshotPillUiState()
        val values =
            resolveReadoutValues(
                prediction = prediction,
                aligned = input.aligned,
                settlementSnapshot = input.settlementSnapshot,
                isHistoricalLocked = input.isHistoricalLocked,
            )
        val priceToBeat = resolveReadoutPriceToBeat(prediction, input.settlementSnapshot, input.isHistoricalLocked)
        val targetTimestamp = resolveReadoutTimestamp(prediction, input.settlementSnapshot, input.isHistoricalLocked)
        val title = "Round Snapshot: ${baseAssetSymbol(prediction.symbol)} ${prediction.horizonId}"

        val effectiveStale = !input.isHistoricalLocked && (input.aligned?.isBasisStale == true || input.isBasisStale)
        val (effectiveMarketUpProb, effectiveMarketDownProb) =
            resolveMarketOdds(
                isHistoricalLocked = input.isHistoricalLocked,
                settlementSnapshot = input.settlementSnapshot,
                marketImpliedUpProb = input.marketImpliedUpProb,
                marketImpliedDownProb = input.marketImpliedDownProb,
            )
        val marketDegraded = !input.isHistoricalLocked && !input.marketConnected && !input.marketStatus.isNullOrBlank()
        val marketStatusIsStale = isStaleMarketStatus(input.marketStatus)
        val venueProbSum =
            if (effectiveMarketUpProb != null && effectiveMarketDownProb != null) {
                effectiveMarketUpProb + effectiveMarketDownProb
            } else {
                null
            }
        val venueProbSumCoherent =
            venueProbSum != null &&
                venueProbSum.isFinite() &&
                venueProbSum in 0.0..1.0
        val venueGapAllowed =
            !input.isHistoricalLocked &&
                input.marketConnected &&
                !marketStatusIsStale &&
                effectiveMarketUpProb != null &&
                effectiveMarketDownProb != null &&
                venueProbSumCoherent

        val modelUpPct = probabilityPercent(prediction.pUp)
        val modelDownPct = probabilityPercent(prediction.pDown)
        val modelAvailable =
            (modelUpPct != null || modelDownPct != null) &&
                !(modelUpPct == 0.0 && modelDownPct == 0.0)
        val modelSpreadPct =
            if (modelAvailable && modelUpPct != null && modelDownPct != null) {
                abs(modelUpPct - modelDownPct)
            } else {
                null
            }
        val modelPredText =
            if (!modelAvailable) {
                "Model Pred: -- / --"
            } else {
                buildString {
                    append("Model Pred: UP ")
                    append(modelUpPct?.let { format2(it) } ?: "--")
                    append("% / DN ")
                    append(modelDownPct?.let { format2(it) } ?: "--")
                    append("%")
                    if (modelSpreadPct != null) {
                        append(" \u00b7 Spread ")
                        append(format2(modelSpreadPct))
                        append("%")
                    }
                }
            }

        val venueUpPct = effectiveMarketUpProb?.let { it * 100.0 }
        val venueDownPct = effectiveMarketDownProb?.let { it * 100.0 }
        val mktVenueText =
            if (venueUpPct == null || venueDownPct == null) {
                "Mkt Venue: -- / --"
            } else {
                buildString {
                    append("Mkt Venue: UP ")
                    append(format2(venueUpPct))
                    append("% / DN ")
                    append(format2(venueDownPct))
                    append("%")
                    if (venueGapAllowed && modelUpPct != null && modelDownPct != null) {
                        append(" \u00b7 Gap ")
                        append(signed2(modelUpPct - venueUpPct))
                        append("% / ")
                        append(signed2(modelDownPct - venueDownPct))
                        append("%")
                    }
                }
            }
        val mktVenueTone =
            when {
                venueUpPct == null || venueDownPct == null -> SnapshotPillTone.MUTED
                marketDegraded || marketStatusIsStale -> SnapshotPillTone.WARNING
                input.isHistoricalLocked -> SnapshotPillTone.NEUTRAL
                else -> SnapshotPillTone.POSITIVE
            }

        val validSettledRows = input.scopedRows.filter { it.settled && (it.realizedPrice ?: 0.0) > 0.0 }
        val dir = UpDownHitRate.calculate(validSettledRows)
        val coneTotal = validSettledRows.size
        val coneHits = validSettledRows.count { it.inCone == true }
        val coneRate = if (coneTotal <= 0) 0.0 else coneHits * 100.0 / coneTotal
        val sampleHorizon =
            input.activeHorizon?.takeIf { it.isNotBlank() && !it.equals("ALL", ignoreCase = true) }
                ?: prediction.horizonId
        val minSample = Thresholds.current().minSettledFor(sampleHorizon)
        val dirTier = qualityTier(dir.rate, dir.total, minSample)
        val coneTier = qualityTier(coneRate, coneTotal, minSample)
        val dirText =
            if (dir.total <= 0) {
                "Dir -- (0/0)"
            } else {
                "Dir ${format1(dir.rate)}% (${dir.hits}/${dir.total})" + (dirTier?.let { " \u00b7 ${it.label}" } ?: "")
            }
        val coneText =
            if (coneTotal <= 0) {
                "Cone -- (0/0)"
            } else {
                "Cone ${format1(coneRate)}% ($coneHits/$coneTotal)" + (coneTier?.let { " \u00b7 ${it.label}" } ?: "")
            }

        val predicted = values.predictedPrice
        val realized = values.realizedPrice
        val delta =
            if (predicted != null && priceToBeat != null && priceToBeat > 0.0) {
                predicted - priceToBeat
            } else {
                null
            }
        val deltaPct =
            if (delta != null && priceToBeat != null && priceToBeat > 0.0) {
                (delta / priceToBeat) * 100.0
            } else {
                null
            }
        val error =
            if (predicted != null && realized != null && realized > 0.0) {
                realized - predicted
            } else {
                null
            }
        val errorPct =
            if (error != null && realized != null && realized > 0.0) {
                (error / realized) * 100.0
            } else {
                null
            }
        val predDeltaText =
            if (!values.settled) {
                if (delta != null && deltaPct != null) {
                    "Pred \u0394 ${signed2(delta)} (${signed2(deltaPct)}%)"
                } else {
                    "Pred \u0394 --"
                }
            } else {
                if (error != null && errorPct != null) {
                    "Pred Err ${signed2(error)} (${signed2(errorPct)}%)"
                } else {
                    "Pred Err --"
                }
            }
        val predDeltaTone =
            when {
                !values.settled && delta != null -> toneForSign(delta)
                values.settled && error != null -> toneForSign(error)
                else -> SnapshotPillTone.MUTED
            }

        val predictedBase = predicted?.let { "$" + format2(it) } ?: "--"
        val realizedBase = realized?.let { "$" + format2(it) } ?: "--"
        val predictedInline =
            if (predicted != null && deltaPct != null) {
                "$predictedBase (${signed2(deltaPct)}%)"
            } else {
                predictedBase
            }
        val realizedInline =
            if (realized != null && values.settled && errorPct != null) {
                "$realizedBase (${signed2(errorPct)}% err)"
            } else {
                realizedBase
            }

        val settlementStatusText =
            if (values.settled) {
                if (values.inCone == true) "Settled (hit)" else "Settled (miss)"
            } else {
                "Awaiting result"
            }
        val settlementTone =
            when {
                !values.settled -> SnapshotPillTone.WARNING
                values.inCone == true -> SnapshotPillTone.POSITIVE
                else -> SnapshotPillTone.NEGATIVE
            }
        val errorPctValue = values.errorPct
        val deviationText =
            if (values.settled && errorPctValue != null) {
                "${signed2(errorPctValue)}%"
            } else {
                "--%"
            }
        val rangeText =
            when {
                !values.settled -> "Awaiting result"
                values.inCone == true -> "Inside range"
                else -> "Outside range"
            }
        val badgeText =
            resolveReadoutBadgeText(
                prediction = prediction,
                aligned = input.aligned,
                isHistoricalLocked = input.isHistoricalLocked,
                basisValue = values.basisOffset,
            )
        val deviationRangeText =
            "$deviationText \u00b7 $rangeText" + (badgeText?.let { " \u00b7 $it" } ?: "")
        val deviationRangeTone =
            when {
                !values.settled -> SnapshotPillTone.WARNING
                values.inCone == true -> SnapshotPillTone.POSITIVE
                else -> SnapshotPillTone.NEGATIVE
            }

        val distance = OverlayGeometry.distanceToTarget(input.spotPrice, priceToBeat ?: prediction.basePrice)
        val distanceTone =
            when {
                distance == null -> SnapshotPillTone.MUTED
                distance >= 0.0 -> SnapshotPillTone.POSITIVE
                else -> SnapshotPillTone.NEGATIVE
            }

        val yesAskSource =
            if (!input.isHistoricalLocked && effectiveMarketUpProb != null) {
                effectiveMarketUpProb
            } else {
                values.marketYesAskPrice
            }
        val yesAsk = yesAskSource?.validMarketOddsOrNull()
        val boundUpSource =
            if (effectiveMarketUpProb != null) effectiveMarketUpProb else values.marketYesAskPrice
        val boundDownSource =
            if (effectiveMarketUpProb != null) effectiveMarketDownProb else values.marketDownAskPrice
        val (boundUp, boundDown) = resolveObservedMarketOdds(boundUpSource, boundDownSource)
        val liveNetEdge =
            if (!input.isHistoricalLocked && effectiveMarketUpProb != null) {
                kotlin.math.abs(prediction.pUp - effectiveMarketUpProb) - 0.01
            } else {
                values.netEdge
            }
        val displayedNetEdge = resolveDisplayNetEdge(liveNetEdge, boundUp, boundDown)
        val yesAskText = yesAsk?.let { format4(it) } ?: "--"
        val netEdgeText = displayedNetEdge?.let { signed4(it) } ?: "--"
        val brier = values.brierContribution?.let { format4(it) } ?: "--"
        val logLoss = values.logLossContribution?.let { format4(it) } ?: "--"

        val signalTierSampleText =
            listOfNotNull(
                dirTier?.let { "${it.label} dir" },
                coneTier?.let { "${it.label} cone (venue)" },
            ).joinToString(" \u00b7 ").ifBlank { "--" }

        val provenanceNote =
            if (values.provenance == ReadoutProvenance.SNAPSHOT) "Source: locked snapshot." else "Source: live row."
        val staleness = resolveReadoutStaleness(effectiveStale, input.isHistoricalLocked)
        val basisValue = values.basisOffset
        val settlementHint = "Pending until the round closes, then hit or miss. $provenanceNote"
        val priceToBeatHint =
            "Target price the live price must beat at the round close. ${resolveSettlementAnchor(prediction).detail}. $provenanceNote"
        val basisHint =
            "Spot minus the oracle reference price, in USD. It shows how far Spot sits from the oracle feed. Source: ${input.oracleSourceLabel}, $staleness. $provenanceNote"

        val pills =
            listOf(
                SnapshotPill(
                    text = modelPredText,
                    tone = if (modelAvailable) SnapshotPillTone.NEUTRAL else SnapshotPillTone.MUTED,
                ),
                SnapshotPill(text = mktVenueText, tone = mktVenueTone),
                SnapshotPill(
                    text = dirText,
                    tone = dirTier?.let { tierTone(it) } ?: SnapshotPillTone.MUTED,
                ),
                SnapshotPill(
                    text = coneText,
                    tone = coneTier?.let { tierTone(it) } ?: SnapshotPillTone.MUTED,
                ),
                SnapshotPill(text = predDeltaText, tone = predDeltaTone),
            )

        return SnapshotPillUiState(
            visible = true,
            title = title,
            headerBadge = formatReadoutHeaderBadge(targetTimestamp, input.isHistoricalLocked),
            isLocked = input.isHistoricalLocked,
            pills = pills,
            settlementStatusText = settlementStatusText,
            settlementTone = settlementTone,
            deviationRangeText = deviationRangeText,
            deviationRangeTone = deviationRangeTone,
            priceToBeatText = priceToBeat?.let { "$" + format2(it) } ?: "--",
            distanceToTargetText = distance?.let { signed2(it) } ?: "--",
            distanceTone = distanceTone,
            predictedRealizedText = "$predictedInline / $realizedInline",
            basisOffsetText = basisValue?.let { format5(it) } ?: "--",
            basisTone = if (effectiveStale) SnapshotPillTone.WARNING else SnapshotPillTone.NEUTRAL,
            recordedAskNetEdgeText = "$yesAskText / $netEdgeText",
            brierLogLossText = "$brier / $logLoss",
            signalTierSampleText = signalTierSampleText,
            settlementHint = settlementHint,
            priceToBeatHint = priceToBeatHint,
            basisHint = basisHint,
        )
    }

    /** Applies the shipped quality-tier boundaries; [sample] is the settled count. */
    fun qualityTier(
        ratePct: Double,
        sample: Int,
        minSample: Int,
    ): SignalTier? {
        if (sample <= 0 || !ratePct.isFinite()) return null
        val rate = ratePct.coerceIn(0.0, 100.0)
        return when {
            rate >= 85.0 - 1e-9 -> if (sample >= minSample) SignalTier.SUPERIOR else SignalTier.SUPERIOR_LOW_N
            rate >= 70.0 - 1e-9 -> SignalTier.STRONG
            rate >= 55.0 - 1e-9 -> SignalTier.MODERATE
            else -> SignalTier.WEAK
        }
    }

    private fun probabilityPercent(probability: Double?): Double? = probability?.takeIf { it.isFinite() && it in 0.0..1.0 }?.times(100.0)

    private fun isStaleMarketStatus(status: String?): Boolean {
        val value = status?.trim()?.lowercase(Locale.US) ?: return true
        if (value == "live") return false
        return value.contains("stale") ||
            value.contains("partial") ||
            value.contains("error") ||
            value.contains("unavailable") ||
            value.contains("invalid") ||
            value.contains("no active") ||
            value.contains("not found") ||
            value.contains("unsupported") ||
            value.contains("connecting") ||
            value.contains("missing")
    }

    private fun tierTone(tier: SignalTier): SnapshotPillTone =
        when (tier) {
            SignalTier.SUPERIOR, SignalTier.STRONG -> SnapshotPillTone.POSITIVE
            SignalTier.SUPERIOR_LOW_N, SignalTier.MODERATE -> SnapshotPillTone.WARNING
            SignalTier.WEAK -> SnapshotPillTone.NEGATIVE
        }

    private fun toneForSign(value: Double): SnapshotPillTone =
        when {
            value > 0.0 -> SnapshotPillTone.POSITIVE
            value < 0.0 -> SnapshotPillTone.NEGATIVE
            else -> SnapshotPillTone.NEUTRAL
        }

    private fun format1(value: Double): String = String.format(Locale.US, "%.1f", value)

    private fun format2(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun format4(value: Double): String = String.format(Locale.US, "%.4f", value)

    private fun format5(value: Double): String = String.format(Locale.US, "%.5f", value)

    private fun signed2(value: Double): String = String.format(Locale.US, "%+.2f", value)

    private fun signed4(value: Double): String = String.format(Locale.US, "%+.4f", value)
}
