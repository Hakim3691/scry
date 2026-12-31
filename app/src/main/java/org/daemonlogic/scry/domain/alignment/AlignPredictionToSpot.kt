package org.daemonlogic.scry.domain.alignment

import android.util.Log
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.VenueAnchorGuard

/**
 * Source of the oracle basis used by [alignPredictionToSpot].
 *
 * `ONCHAIN_PROXY` is the live Chainlink BSC feed (BNB only today). `SNAPSHOT` is the
 * basis captured on the prediction row at issue time. `FUTURES_INDEX_EXCEPTION` is a
 * reserved slot that is never enabled without explicit approval. `NONE` means no
 * usable basis could be derived.
 */
enum class OracleSource {
    ONCHAIN_PROXY,
    SNAPSHOT,
    FUTURES_INDEX_EXCEPTION,
    NONE,
}

/**
 * Explicit, non-null provenance tag attached to every alignment result.
 *
 * `LIVE_ORACLE` means a live oracle tick was used. `SNAPSHOT_BASIS` means the basis
 * stored on the prediction row was used. `NONE` means no usable basis exists.
 */
enum class BasisProvenance {
    LIVE_ORACLE,
    SNAPSHOT_BASIS,
    NONE,
}

fun OracleSource.toBasisProvenance(): BasisProvenance =
    when (this) {
        OracleSource.ONCHAIN_PROXY, OracleSource.FUTURES_INDEX_EXCEPTION -> BasisProvenance.LIVE_ORACLE
        OracleSource.SNAPSHOT -> BasisProvenance.SNAPSHOT_BASIS
        OracleSource.NONE -> BasisProvenance.NONE
    }

/** A live Binance Spot tick used as the alignment anchor. */
data class SpotTick(
    val priceUsd: Double,
    val timestampMs: Long = 0L,
)

/** An optional oracle tick (live on-chain or snapshot) used to derive a basis. */
data class OracleTick(
    val priceUsd: Double,
    val updatedAtMs: Long,
    val source: OracleSource = OracleSource.ONCHAIN_PROXY,
)

/** Config-driven asset/oracle registry entry. */
data class AssetOracleConfig(
    val baseSymbol: String,
    val spotPair: String,
    val chainlinkBscFeedAddress: String?,
    val basisStaleThresholdMs: Long,
    val mapped: Boolean = chainlinkBscFeedAddress != null,
) {
    companion object {
        fun unmapped(
            baseSymbol: String,
            basisStaleThresholdMs: Long = 60_000L,
        ): AssetOracleConfig {
            val base = baseSymbol.removeSuffix("USDT").uppercase()
            return AssetOracleConfig(base, "${base}USDT", null, basisStaleThresholdMs, false)
        }
    }
}

/** Config-driven registry of base symbol -> spot pair / Chainlink feed / staleness threshold. */
object AssetOracleRegistry {
    private const val BNB_FEED = "0x0567F2323251f0Aab15c8dFb1967E4e8A7D42aeE"
    private const val DEFAULT_STALE_THRESHOLD_MS = 60_000L

    fun configFor(
        symbolOrBase: String,
        basisStaleThresholdMs: Long = DEFAULT_STALE_THRESHOLD_MS,
    ): AssetOracleConfig {
        val base = symbolOrBase.removeSuffix("USDT").uppercase()
        val feed = if (base == "BNB") BNB_FEED else null
        return AssetOracleConfig(base, "${base}USDT", feed, basisStaleThresholdMs, feed != null)
    }

    fun isMapped(symbolOrBase: String): Boolean = configFor(symbolOrBase).mapped
}

/**
 * Alignment output. Nullability is strict: [oracleBasisOffsetUsd] is null (N/A) for
 * unmapped/non-BNB coins or when no basis could be derived.
 *
 * Sign convention (preserved from Scry): basis = spot - oracleReference
 * (see PredictionTelemetryCalculator.telemetry()). This module never flips it.
 */
data class AlignedPrediction(
    val binanceSpotUsd: Double,
    val oracleBasisOffsetUsd: Double?,
    val oracleSource: OracleSource,
    val isBasisStale: Boolean,
    val estimatedOracleUsd: Double?,
    val targetSpotEquivalentUsd: Double?,
    val spotDeltaToTargetUsd: Double?,
    val priceToBeatSpotUsd: Double? = null,
    /** Explicit provenance tag. Never null. */
    val provenance: BasisProvenance = oracleSource.toBasisProvenance(),
    /** Timestamp when the basis value was captured, or null when no basis exists. */
    val basisCapturedAtMs: Long? = null,
    /** Staleness age in milliseconds used for [isBasisStale], or null when no basis exists. */
    val basisAgeMs: Long? = null,
)

/**
 * Pure alignment of a prediction row to the live Binance Spot tick.
 *
 * Formulas (Scry sign convention basis = spot - oracleReference):
 *   - binanceSpotUsd = live spot price
 *   - oracleBasisOffsetUsd = spot - oracle  (live) or the stored snapshot basis
 *   - estimatedOracleUsd = binanceSpotUsd - oracleBasisOffsetUsd  (when basis present)
 *   - priceToBeatSpotUsd = prediction.basePrice (previous-horizon close; Spot-anchored)
 *   - targetSpotEquivalentUsd = priceToBeatSpotUsd (the value the price must beat)
 *   - spotDeltaToTargetUsd = binanceSpotUsd - targetSpotEquivalentUsd
 *
 * Staleness: an oracle tick is stale when
 *   (spotTick.timestampMs + clockOffsetMs - oracleTick.updatedAtMs) > threshold.
 * clockOffsetMs normalises the local clock to synced UTC server time.
 */
fun alignPredictionToSpot(
    spotTick: SpotTick,
    oracleTick: OracleTick? = null,
    prediction: PredictionEntity,
    clockOffsetMs: Long = 0L,
    assetConfig: AssetOracleConfig? = null,
    basisStaleThresholdMs: Long? = null,
    nowMs: Long? = null,
    enableFuturesIndexException: Boolean = false,
    futuresIndexPriceUsd: Double? = null,
    /**
     * Frozen reference clock for historical lock (epoch millis). When set, staleness
     * age is measured against this fixed instant instead of the advancing clock, so a
     * locked historical row keeps the basis state it had at snapshot capture.
     */
    frozenAtMs: Long? = null,
): AlignedPrediction {
    val config = assetConfig ?: AssetOracleRegistry.configFor(prediction.symbol)
    val threshold = basisStaleThresholdMs ?: config.basisStaleThresholdMs
    val currentSpot = spotTick.priceUsd
    val effectiveNow = frozenAtMs ?: nowMs ?: spotTick.timestampMs
    val stalenessNow = if (frozenAtMs != null) frozenAtMs else effectiveNow + clockOffsetMs

    var basis: Double? = null
    var source = OracleSource.NONE
    var stale = false
    var basisCapturedAtMs: Long? = null
    var basisAgeMs: Long? = null

    // Disabled by default: only an explicit opt-in can use the futures-index exception path.
    if (enableFuturesIndexException && futuresIndexPriceUsd != null) {
        basis = currentSpot - futuresIndexPriceUsd
        source = OracleSource.FUTURES_INDEX_EXCEPTION
        stale = false
        basisCapturedAtMs = effectiveNow
        basisAgeMs = 0L
    } else if (config.mapped) {
        // Unmapped (non-BNB) assets never get a live proxy basis.
        if (oracleTick != null) {
            basis = currentSpot - oracleTick.priceUsd
            source = oracleTick.source
            val capturedAt = oracleTick.updatedAtMs
            val age = stalenessNow - capturedAt
            basisCapturedAtMs = capturedAt
            basisAgeMs = age
            stale = age > threshold
        } else {
            val stored = prediction.oracleBasisOffsetUsd
            if (stored.isFinite()) {
                basis = stored
                source = OracleSource.SNAPSHOT
                // A frozen historical snapshot basis is captured at the lock instant and
                // does not age while the lock stays active.
                val capturedAt = if (frozenAtMs != null) frozenAtMs else prediction.issuedTimestamp
                val age = stalenessNow - capturedAt
                basisCapturedAtMs = capturedAt
                basisAgeMs = age
                stale = age > threshold
            }
        }
    }

    val estimatedOracle = if (basis != null) currentSpot - basis else null
    // Target is anchored on the price to beat (previous-horizon close), not the model
    // forecast. When a basis is present the previous close is oracle-anchored; the
    // spot-equivalent target keeps the basis as a separate spread.
    // Venue price-to-beat is already identity-matched upstream; keep it as-is (no
    // quarantine/override). Only emit a diagnostic when it drifts beyond 2% from the
    // round anchor (base price).
    val venuePriceToBeat = prediction.venuePriceToBeat
    if (venuePriceToBeat != null && VenueAnchorGuard.isDivergent(venuePriceToBeat, prediction.basePrice)) {
        Log.d(
            "AlignPredictionToSpot",
            "VENUE_ANCHOR_DRIFT_WARN symbol=${prediction.symbol} venuePriceToBeat=$venuePriceToBeat " +
                "anchor=${prediction.basePrice} divergencePct=${VenueAnchorGuard.divergencePercent(venuePriceToBeat, prediction.basePrice)}",
        )
    }
    val priceToBeatSpot = venuePriceToBeat ?: prediction.basePrice
    val targetSpotEquivalent = priceToBeatSpot
    val spotDelta = currentSpot - targetSpotEquivalent

    return AlignedPrediction(
        binanceSpotUsd = currentSpot,
        oracleBasisOffsetUsd = basis,
        oracleSource = source,
        isBasisStale = stale,
        estimatedOracleUsd = estimatedOracle,
        targetSpotEquivalentUsd = targetSpotEquivalent,
        spotDeltaToTargetUsd = spotDelta,
        priceToBeatSpotUsd = priceToBeatSpot,
        provenance = source.toBasisProvenance(),
        basisCapturedAtMs = basisCapturedAtMs,
        basisAgeMs = basisAgeMs,
    )
}

/**
 * Single spot price snapshot shared across UI regions for one frame/asset so prices never
 * drift between the coin selector label, Spot sub-header, chart pill and readout.
 */
data class AlignedSpotState(
    val spotPrice: Double,
    val priceToBeatSpotUsd: Double?,
    val targetSpotEquivalentUsd: Double?,
    val spotDeltaToTargetUsd: Double?,
    val oracleBasisOffsetUsd: Double?,
    val isBasisStale: Boolean = false,
    val basisProvenance: BasisProvenance = BasisProvenance.NONE,
    val basisCapturedAtMs: Long? = null,
)

/** Overload accepting raw spot/oracle prices for convenience. */
fun alignPredictionToSpot(
    spotPriceUsd: Double,
    oraclePriceUsd: Double?,
    prediction: PredictionEntity,
    oracleUpdatedAtMs: Long? = null,
    clockOffsetMs: Long = 0L,
    basisStaleThresholdMs: Long = 60_000L,
    assetConfig: AssetOracleConfig? = null,
    spotTimestampMs: Long = 0L,
    enableFuturesIndexException: Boolean = false,
    futuresIndexPriceUsd: Double? = null,
    frozenAtMs: Long? = null,
): AlignedPrediction =
    alignPredictionToSpot(
        spotTick = SpotTick(spotPriceUsd, spotTimestampMs),
        oracleTick = oraclePriceUsd?.let { OracleTick(it, oracleUpdatedAtMs ?: 0L) },
        prediction = prediction,
        clockOffsetMs = clockOffsetMs,
        assetConfig = assetConfig,
        basisStaleThresholdMs = basisStaleThresholdMs,
        nowMs = null,
        enableFuturesIndexException = enableFuturesIndexException,
        futuresIndexPriceUsd = futuresIndexPriceUsd,
        frozenAtMs = frozenAtMs,
    )
