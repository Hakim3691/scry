package org.daemonlogic.scry.domain.ensemble

import org.daemonlogic.scry.domain.adaptive.AdaptiveConfig
import org.daemonlogic.scry.domain.quant.ModelState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.max as kotlinMax

/** One member of the live forecast ensemble: W1-W3 deterministic legs and W4 (Chronos-3). */
data class EnsembleMember(
    val id: String,
    val weightSymbol: String,
    val modelLabel: String,
    val term: String,
)

data class WeightedMember(
    val member: EnsembleMember,
    val weight: Double,
)

/**
 * Single source of truth for the W1-W4 ensemble contract.
 *
 * The ensemble has exactly four possible members: W1 momentum, W2 liquidity pain
 * path, W3 alpha residual and W4 Chronos-3. Mounting W4 rebalances the whole ensemble
 * so sum(W) = 1.000: W4 receives [MOUNTED_MEMBER_WEIGHT] and the core tri-factor is
 * scaled down proportionally into the remaining budget.
 */
object EnsembleWeighting {
    const val CORE_MODEL_COUNT = 3
    const val MAX_MODEL_COUNT = 4

    /** Share of the ensemble handed to the mounted W4 model. */
    const val MOUNTED_MEMBER_WEIGHT = 0.10

    /** AdamW optimizer for numerically stable online ensemble learning. */
    const val ADAMW_LR_INITIAL = 0.01
    const val ADAMW_BETA1 = 0.9
    const val ADAMW_BETA2 = 0.999
    const val ADAMW_EPSILON = 1e-8

    /** Target allowable error for the exponential penalty in the loss function. */
    const val ALLOWABLE_ERROR = 0.0025

    /** Exponential penalty steepness for errors above [ALLOWABLE_ERROR]. */
    const val PENALTY_STEEPNESS = 500.0

    /** Legacy SPA gradient multiplier, kept for callers that still read the constant. */
    const val SGD_GRADIENT_MULTIPLIER = 100_000.0

    const val CHRONOS_ID = "chronos"
    const val MOMENTUM_ID = "momentum"
    const val TRANSFORMER_ID = "transformer"
    const val ALPHA_ID = "alpha-residual"

    /** Non-technical, mobile-friendly engine names (v1.1.3). */
    const val AI_DECISION_ENGINE = "AI Decision Engine"
    const val DETERMINISTIC_FALLBACK = "Deterministic Fallback"
    const val MARKET_REGIME_ENGINE = "Market Regime Engine"
    const val NEWS_CATALYST_ENGINE = "News Catalyst Engine"
    const val LIQUIDITY_EXECUTION_ENGINE = "Liquidity Execution Engine"

    private val CORE_MEMBERS =
        listOf(
            EnsembleMember(MOMENTUM_ID, "W1", "Momentum Engine", "M1(t)"),
            EnsembleMember(TRANSFORMER_ID, "W2", "Context Engine", "M2(t)"),
            EnsembleMember(ALPHA_ID, "W3", "Anomaly Engine", "M3(t)"),
        )

    private val MOUNTED_MEMBERS =
        listOf(
            EnsembleMember(CHRONOS_ID, "W4", "Price Engine", "M4(t)"),
        )

    /** Per-weight second-moment estimates for AdamW, indexed W1, W2, W3, W4. */
    private val adamwSecondMoments = DoubleArray(MAX_MODEL_COUNT)

    /** Mounted model ids in canonical order, tolerant of case and duplicates. */
    fun mountedExtraIds(extraModelIds: Collection<String>): List<String> =
        MOUNTED_MEMBERS
            .map { it.id }
            .filter { id -> extraModelIds.any { it.equals(id, ignoreCase = true) } }

    fun activeModelCount(extraModelIds: Collection<String>): Int = CORE_MODEL_COUNT + mountedExtraIds(extraModelIds).size

    fun activeMembers(extraModelIds: Collection<String>): List<EnsembleMember> {
        val mounted = mountedExtraIds(extraModelIds).toSet()
        return CORE_MEMBERS + MOUNTED_MEMBERS.filter { it.id in mounted }
    }

    fun weightOf(
        state: ModelState,
        memberId: String,
    ): Double =
        when (memberId) {
            MOMENTUM_ID -> state.weightK
            TRANSFORMER_ID -> state.weightP
            ALPHA_ID -> state.weightAlpha
            CHRONOS_ID -> state.weight4
            else -> 0.0
        }

    fun weightVector(
        state: ModelState,
        extraModelIds: Collection<String>,
    ): List<WeightedMember> = activeMembers(extraModelIds).map { WeightedMember(it, weightOf(state, it.id)) }

    fun totalWeight(
        state: ModelState,
        extraModelIds: Collection<String>,
    ): Double = weightVector(state, extraModelIds).sumOf { it.weight }

    /**
     * Rebalance [state] in place so the active members sum to 1.000.
     * Core weights keep their relative split inside the remaining budget.
     */
    fun rebalanceForMountedModels(
        state: ModelState,
        extraModelIds: Collection<String>,
    ) {
        val mounted = mountedExtraIds(extraModelIds)
        val mountedBudget = (MOUNTED_MEMBER_WEIGHT * mounted.size).coerceAtMost(1.0)
        val coreBudget = (1.0 - mountedBudget).coerceAtLeast(0.0)

        val core = listOf(abs(state.weightK), abs(state.weightP), abs(state.weightAlpha))
        val coreTotal = core.sum()
        if (coreTotal > 1e-9) {
            state.weightK = core[0] / coreTotal * coreBudget
            state.weightP = core[1] / coreTotal * coreBudget
            state.weightAlpha = core[2] / coreTotal * coreBudget
        } else {
            state.weightK = coreBudget / 3.0
            state.weightP = coreBudget / 3.0
            state.weightAlpha = coreBudget / 3.0
        }

        state.weight4 = if (CHRONOS_ID in mounted) MOUNTED_MEMBER_WEIGHT else 0.0
    }

    /**
     * One settled-prediction AdamW step for W1-W4, followed by an abs renormalisation
     * so sum(W) = 1.000.
     */
    fun applyAdamWStep(
        state: ModelState,
        errorMu: Double,
        muK: Double,
        muP: Double,
        muAlpha: Double,
        muW4: Double,
        step: Int,
    ) {
        if (!errorMu.isFinite()) return

        val gradients = doubleArrayOf(muK, muP, muAlpha, muW4)
        for (index in gradients.indices) {
            val gradient = gradients[index]
            val magnitude = abs(gradient)
            val penalty =
                if (magnitude > ALLOWABLE_ERROR) {
                    exp(-PENALTY_STEEPNESS * (magnitude - ALLOWABLE_ERROR))
                } else {
                    1.0
                }
            adamwSecondMoments[index] =
                (
                    ADAMW_BETA2 * adamwSecondMoments[index] +
                        (1.0 - ADAMW_BETA2) * gradient * gradient * penalty
                ).coerceAtLeast(ADAMW_EPSILON)
        }

        val t = step.toDouble()
        val lrCorrected =
            ADAMW_LR_INITIAL *
                (sqrt(1.0 - Math.pow(ADAMW_BETA2, t)) / (1.0 - Math.pow(ADAMW_BETA1, t)))

        val weights = doubleArrayOf(state.weightK, state.weightP, state.weightAlpha, state.weight4)
        for (index in weights.indices) {
            weights[index] +=
                lrCorrected * errorMu * gradients[index] /
                kotlinMax(adamwSecondMoments[index], ADAMW_EPSILON)
        }
        state.weightK = weights[0]
        state.weightP = weights[1]
        state.weightAlpha = weights[2]
        state.weight4 = weights[3]

        normaliseWeights(state)
        if (state.weightK + state.weightP + state.weightAlpha + state.weight4 > 1e-9) {
            state.mode = "Live SGD Active"
        }
    }

    /**
     * Online Multiplicative Weights Update.
     *
     * Each active member is multiplied by `exp(-learningRate * squaredError)`, floored at
     * [AdaptiveConfig.ENSEMBLE_MIN_WEIGHT] and normalised so active members sum to 1.000.
     */
    fun applyMultiplicativeWeightsUpdate(
        state: ModelState,
        squaredErrors: Map<String, Double>,
        learningRate: Double = AdaptiveConfig.ENSEMBLE_LEARNING_RATE,
        minWeight: Double = AdaptiveConfig.ENSEMBLE_MIN_WEIGHT,
    ) {
        val mounted = if (state.weight4 > 0.0) listOf(CHRONOS_ID) else emptyList()
        val members = activeMembers(mounted)
        if (members.isEmpty()) return

        val scaled = DoubleArray(members.size)
        for ((index, member) in members.withIndex()) {
            val share = abs(weightOf(state, member.id))
            val error =
                squaredErrors[member.id]
                    ?.takeIf { it.isFinite() }
                    ?.coerceAtLeast(0.0)
                    ?: 0.0
            val base = if (share > 0.0) share else minWeight
            scaled[index] = base * exp(-learningRate * error)
        }

        val normalised = normaliseWithFloor(scaled, minWeight)
        for ((index, member) in members.withIndex()) {
            when (member.id) {
                MOMENTUM_ID -> state.weightK = normalised[index]
                TRANSFORMER_ID -> state.weightP = normalised[index]
                ALPHA_ID -> state.weightAlpha = normalised[index]
                CHRONOS_ID -> state.weight4 = normalised[index]
            }
        }
        state.mode = "Adaptive MWU Active"
    }

    /** Renormalise the four shares so sum(W) = 1.000 without changing their sign mix. */
    private fun normaliseWeights(state: ModelState) {
        val shares =
            doubleArrayOf(
                abs(state.weightK),
                abs(state.weightP),
                abs(state.weightAlpha),
                abs(state.weight4),
            )
        val total = shares.sum()
        if (total > 1e-9) {
            state.weightK = shares[0] / total
            state.weightP = shares[1] / total
            state.weightAlpha = shares[2] / total
            state.weight4 = shares[3] / total
        }
    }

    /** Normalise shares to 1.000 while nobody falls below [floor]. */
    private fun normaliseWithFloor(
        values: DoubleArray,
        floor: Double,
    ): DoubleArray {
        if (values.isEmpty()) return values
        val effectiveFloor = floor.coerceIn(0.0, 1.0 / values.size)
        var weights = values.map { kotlinMax(it, 0.0) }.toDoubleArray()
        var total = weights.sum()
        if (total <= 0.0) {
            weights = DoubleArray(values.size) { 1.0 / values.size }
            total = 1.0
        }
        for (index in weights.indices) weights[index] /= total

        repeat(32) {
            val clamped = BooleanArray(weights.size)
            var deficit = 0.0
            for (index in weights.indices) {
                if (weights[index] < effectiveFloor) {
                    deficit += effectiveFloor - weights[index]
                    weights[index] = effectiveFloor
                    clamped[index] = true
                }
            }
            if (deficit <= 1e-12) return weights
            var free = 0.0
            for (index in weights.indices) if (!clamped[index]) free += weights[index]
            if (free <= 1e-12) return weights
            for (index in weights.indices) {
                if (!clamped[index]) weights[index] -= deficit * (weights[index] / free)
            }
        }
        return weights
    }

    fun factorLabel(modelCount: Int): String =
        when (modelCount) {
            CORE_MODEL_COUNT -> "TRI-FACTOR"
            4 -> "QUAD-FACTOR"
            else -> "MULTI-FACTOR"
        }

    fun modelTypeLabel(modelCount: Int): String =
        when (modelCount) {
            CORE_MODEL_COUNT -> "Tri-Factor"
            4 -> "Quad-Factor"
            else -> "Multi-Factor"
        }

    /** Legacy settled-SGD step for W1-W4; AdamW is the production update. */
    fun applySettledSgdStep(
        state: ModelState,
        errorMu: Double,
        muK: Double,
        muP: Double,
        muAlpha: Double,
        muW4: Double,
    ) {
        if (!errorMu.isFinite()) return

        val lr = 500.0
        state.weightK += lr * errorMu * muK
        state.weightP += lr * errorMu * muP
        state.weightAlpha += lr * errorMu * muAlpha
        state.weight4 += lr * errorMu * muW4

        normaliseWeights(state)
        state.mode = "Live SGD Active"
    }

    fun forecastTitle(modelCount: Int): String = "${factorLabel(modelCount)} ENSEMBLE TARGET FORECASTS"

    /** Live formula subheader, e.g. `Ensemble_t = W1*M1(t) + ... + W4*M4(t) [sum W = 1.000]`. */
    fun formula(modelCount: Int): String {
        val terms =
            (1..modelCount.coerceIn(CORE_MODEL_COUNT, MAX_MODEL_COUNT))
                .joinToString(" + ") { "W$it*M$it(t)" }
        return "Ensemble_t = $terms  [sum W = 1.000]"
    }
}
