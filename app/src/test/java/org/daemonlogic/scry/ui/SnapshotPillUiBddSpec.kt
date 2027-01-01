package org.daemonlogic.scry.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.daemonlogic.scry.data.db.PredictionEntity
import org.daemonlogic.scry.domain.toSettlementSnapshot
import org.daemonlogic.scry.ui.components.SelectedPointReadout
import org.daemonlogic.scry.ui.model.SignalTier
import org.daemonlogic.scry.ui.model.SnapshotPillInput
import org.daemonlogic.scry.ui.model.SnapshotPillMapper
import org.daemonlogic.scry.ui.viewmodel.PredictionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnapshotPillUiBddSpec {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `live pills derive spread gap tiers and predicted delta from existing data`() {
        val row =
            prediction(
                id = "live-1",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    spotPrice = 462.00,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.61,
                    marketConnected = true,
                    marketStatus = "Live",
                    scopedRows = metricRows(dirHits = 7, coneHits = 12, total = 15),
                    activeHorizon = "5m",
                ),
            )

        assertTrue(state.visible)
        assertEquals("[LIVE]", state.headerBadge.substringBefore(" "))
        val texts = state.pills.map { it.text }
        assertTrue(texts.contains("Model Pred: UP 34.97% / DN 65.03% \u00b7 Spread 30.06%"))
        assertTrue(texts.contains("Mkt Venue: UP 42.00% / DN 61.00%"))
        assertTrue(texts.contains("Dir 46.7% (7/15) \u00b7 WEAK"))
        assertTrue(texts.contains("Cone 80.0% (12/15) \u00b7 STRONG"))
        assertTrue(texts.contains("Pred \u0394 -0.19 (-0.04%)"))
        assertEquals("$461.86 (-0.04%) / --", state.predictedRealizedText)
        assertEquals("WEAK dir \u00b7 STRONG cone (venue)", state.signalTierSampleText)
    }

    @Test
    fun `locked snapshot ignores live venue odds and suppresses model gap`() {
        val row =
            prediction(
                id = "locked-1",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 463.18,
                venuePriceToBeat = 462.55,
                settled = true,
                realizedPrice = 461.85,
                inCone = false,
                errorPct = -0.29,
                marketYesAskPrice = 0.44,
                marketDownAskPrice = 0.56,
            )
        val snapshot = row.toSettlementSnapshot()
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    isHistoricalLocked = true,
                    settlementSnapshot = snapshot,
                    marketImpliedUpProb = 0.91,
                    marketImpliedDownProb = 0.09,
                    marketConnected = true,
                    marketStatus = "Live",
                    scopedRows = metricRows(dirHits = 7, coneHits = 12, total = 15),
                    activeHorizon = "5m",
                ),
            )

        assertEquals("[LOCKED]", state.headerBadge.substringBefore(" "))
        val venuePill = state.pills.first { it.text.startsWith("Mkt Venue") }
        assertEquals("Mkt Venue: UP 44.00% / DN 56.00%", venuePill.text)
        assertFalse(venuePill.text.contains("Gap"))
        assertTrue(state.pills.any { it.text == "Pred Err -1.33 (-0.29%)" })
        assertEquals("$463.18 (+0.14%) / $461.85 (-0.29% err)", state.predictedRealizedText)
    }

    @Test
    fun `gap is suppressed when venue odds are missing or stale`() {
        val row =
            prediction(
                id = "gap-1",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val missing =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = null,
                    marketImpliedDownProb = null,
                    marketConnected = false,
                ),
            )
        assertEquals("Mkt Venue: -- / --", missing.pills[1].text)

        val stale =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.61,
                    marketConnected = true,
                    marketStatus = "Stale",
                ),
            )
        assertEquals("Mkt Venue: UP 42.00% / DN 61.00%", stale.pills[1].text)

        val overRound =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.61,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        // Over-round venue pair (42 + 61 > 100) suppresses Gap.
        assertFalse(overRound.pills[1].text.contains("Gap"))
    }

    @Test
    fun `gap is suppressed when market is disconnected`() {
        val row =
            prediction(
                id = "gap-disconnected",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.58,
                    marketConnected = false,
                    marketStatus = "Live",
                ),
            )
        val pill = state.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertEquals("Mkt Venue: UP 42.00% / DN 58.00%", pill)
        assertFalse(pill.contains("Gap"))
    }

    @Test
    fun `gap is suppressed when market status is null or stale`() {
        val row =
            prediction(
                id = "gap-null-stale",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val nullStatus =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.58,
                    marketConnected = true,
                    marketStatus = null,
                ),
            )
        val nullPill = nullStatus.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertFalse(nullPill.contains("Gap"))

        val staleStatus =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.58,
                    marketConnected = true,
                    marketStatus = "Stale",
                ),
            )
        val stalePill = staleStatus.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertFalse(stalePill.contains("Gap"))
    }

    @Test
    fun `gap is suppressed when venue odds are over round`() {
        val row =
            prediction(
                id = "gap-overround",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.61,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        val overRoundPill = state.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertFalse(overRoundPill.contains("Gap"))
    }

    @Test
    fun `quality tier boundaries honour superior low n and weaker tiers`() {
        assertEquals(SignalTier.SUPERIOR, SnapshotPillMapper.qualityTier(85.0, 20, 20))
        assertEquals(SignalTier.SUPERIOR_LOW_N, SnapshotPillMapper.qualityTier(85.0, 19, 20))
        assertEquals(SignalTier.STRONG, SnapshotPillMapper.qualityTier(84.9, 20, 20))
        assertEquals(SignalTier.STRONG, SnapshotPillMapper.qualityTier(70.0, 20, 20))
        assertEquals(SignalTier.MODERATE, SnapshotPillMapper.qualityTier(69.9, 20, 20))
        assertEquals(SignalTier.MODERATE, SnapshotPillMapper.qualityTier(55.0, 20, 20))
        assertEquals(SignalTier.WEAK, SnapshotPillMapper.qualityTier(54.9, 20, 20))

        val superiorRows = metricRows(dirHits = 7, coneHits = 17, total = 20)
        val superior =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = prediction("tier-1", 0.35, 0.65, 461.86, 462.05, settled = false),
                    scopedRows = superiorRows,
                    activeHorizon = "5m",
                ),
            )
        assertTrue(superior.pills.any { it.text == "Cone 85.0% (17/20) \u00b7 SUPERIOR" })

        val lowRows = metricRows(dirHits = 7, coneHits = 17, total = 19)
        val lowN =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = prediction("tier-2", 0.35, 0.65, 461.86, 462.05, settled = false),
                    scopedRows = lowRows,
                    activeHorizon = "5m",
                ),
            )
        assertTrue(lowN.pills.any { it.text == "Cone 89.5% (17/19) \u00b7 SUPERIOR \u00b7 LOW N" })
    }

    @Test
    fun `predicted delta and realized error preserve explicit signs`() {
        val positiveDelta =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = prediction("delta-1", 0.4, 0.6, predictedPrice = 463.0, venuePriceToBeat = 462.0, settled = false),
                ),
            )
        assertTrue(positiveDelta.pills.any { it.text == "Pred \u0394 +1.00 (+0.22%)" })

        val settledPositive =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction =
                        prediction(
                            "err-1",
                            0.4,
                            0.6,
                            predictedPrice = 463.18,
                            venuePriceToBeat = 462.55,
                            settled = true,
                            realizedPrice = 461.85,
                        ),
                ),
            )
        assertTrue(settledPositive.pills.any { it.text == "Pred Err -1.33 (-0.29%)" })

        val settledNegative =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction =
                        prediction(
                            "err-2",
                            0.4,
                            0.6,
                            predictedPrice = 460.0,
                            venuePriceToBeat = 461.0,
                            settled = true,
                            realizedPrice = 461.0,
                        ),
                ),
            )
        assertTrue(settledNegative.pills.any { it.text == "Pred Err +1.00 (+0.22%)" })
        assertEquals("$460.00 (-0.22%) / $461.00 (+0.22% err)", settledNegative.predictedRealizedText)
    }

    @Test
    fun `round snapshot renders one header timestamp and no duplicate market row`() {
        val row =
            prediction(
                id = "render-1",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    spotPrice = 462.00,
                    marketImpliedUpProb = 0.42,
                    marketImpliedDownProb = 0.61,
                    marketConnected = true,
                    marketStatus = "Live",
                    rowBindingLabel = "Live: 11:50",
                ),
            )
        composeRule.setContent {
            MaterialTheme {
                SelectedPointReadout(state = state)
            }
        }

        composeRule.onNodeWithText("Round Snapshot: BNB 5m").assertExists()
        composeRule.onAllNodesWithText(state.headerBadge).assertCountEquals(1)
        composeRule.onAllNodesWithText("Live:", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Market Up / Down", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("Signal Tier / Sample").assertExists()
        composeRule.onNodeWithText("Mkt Venue: UP 42.00% / DN 61.00%").assertExists()
    }

    @Test
    fun `empty input and coin switch or reset clear stale pill bindings`() {
        val empty = SnapshotPillMapper.map(SnapshotPillInput())
        assertFalse(empty.visible)
        assertTrue(empty.pills.isEmpty())

        val input =
            SnapshotPillInput(
                prediction =
                    prediction(
                        id = "reset-1",
                        pUp = 0.4,
                        pDown = 0.6,
                        predictedPrice = 461.86,
                        venuePriceToBeat = 462.05,
                        settled = false,
                    ),
            )
        val vm = PredictionViewModel()
        vm.updateSnapshotPill(input)
        assertTrue(vm.snapshotPillUiState.value.visible)

        vm.selectCoin("BTCUSDT")
        val switched = vm.snapshotPillUiState.value
        assertFalse(switched.visible)
        assertTrue(switched.pills.isEmpty())

        vm.updateSnapshotPill(input)
        assertTrue(vm.snapshotPillUiState.value.visible)
        vm.clearLedger()
        assertFalse(vm.snapshotPillUiState.value.visible)
    }

    @Test
    fun `live coherent venue renders gap with exact signed values`() {
        val row =
            prediction(
                id = "gap-live-99",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
            )
        val state99 =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.99,
                    marketImpliedDownProb = 0.01,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        val pill99 = state99.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertTrue(pill99.contains("Gap"))
        assertTrue(pill99.contains("-64.03%"))
        assertTrue(pill99.contains("+64.03%"))

        val state82 =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.82,
                    marketImpliedDownProb = 0.18,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        val pill82 = state82.pills.first { it.text.startsWith("Mkt Venue") }.text
        assertTrue(pill82.contains("Gap"))
    }

    @Test
    fun `recorded ask and net edge update with live venue quote`() {
        val row =
            prediction(
                id = "ask-live",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 461.86,
                venuePriceToBeat = 462.05,
                settled = false,
                marketYesAskPrice = 0.87,
                marketDownAskPrice = 0.13,
            )
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    marketImpliedUpProb = 0.99,
                    marketImpliedDownProb = 0.01,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        assertEquals("0.9900 / +0.6303", state.recordedAskNetEdgeText)
    }

    @Test
    fun `recorded ask stays frozen under historical lock`() {
        val row =
            prediction(
                id = "ask-locked",
                pUp = 0.3497,
                pDown = 0.6503,
                predictedPrice = 463.18,
                venuePriceToBeat = 462.55,
                settled = true,
                realizedPrice = 461.85,
                marketYesAskPrice = 0.87,
                marketDownAskPrice = 0.13,
            ).copy(netEdge = kotlin.math.abs(0.3497 - 0.87) - 0.01)
        val snapshot = row.toSettlementSnapshot()
        val state =
            SnapshotPillMapper.map(
                SnapshotPillInput(
                    prediction = row,
                    isHistoricalLocked = true,
                    settlementSnapshot = snapshot,
                    marketImpliedUpProb = 0.99,
                    marketImpliedDownProb = 0.01,
                    marketConnected = true,
                    marketStatus = "Live",
                ),
            )
        assertEquals("0.8700 / +0.5103", state.recordedAskNetEdgeText)
    }

    private fun metricRows(
        dirHits: Int,
        coneHits: Int,
        total: Int,
    ): List<PredictionEntity> =
        (0 until total).map { index ->
            val dirHit = index < dirHits
            prediction(
                id = "metric-$index",
                pUp = 0.6,
                pDown = 0.4,
                predictedPrice = 101.0,
                venuePriceToBeat = 100.0,
                settled = true,
                realizedPrice = if (dirHit) 101.0 else 99.0,
                inCone = index < coneHits,
            )
        }

    private fun prediction(
        id: String,
        pUp: Double,
        pDown: Double,
        predictedPrice: Double,
        venuePriceToBeat: Double,
        settled: Boolean,
        realizedPrice: Double? = null,
        inCone: Boolean? = null,
        errorPct: Double? = null,
        marketYesAskPrice: Double? = null,
        marketDownAskPrice: Double? = null,
    ): PredictionEntity =
        PredictionEntity(
            id = id,
            symbol = "BNBUSDT",
            horizonId = "5m",
            horizonLabel = "5 Minutes",
            modelType = "Test",
            minutes = 5,
            issuedTimestamp = 1_000L,
            targetTimestamp = 1_700_000_000_000L,
            basePrice = 462.0,
            predictedPrice = predictedPrice,
            upperBound = 465.0,
            lowerBound = 459.0,
            muK = 0.0,
            muP = 0.0,
            muAlpha = 0.0,
            settled = settled,
            realizedPrice = realizedPrice,
            errorPct = errorPct,
            inCone = inCone,
            pUp = pUp,
            pDown = pDown,
            marketYesAskPrice = marketYesAskPrice,
            marketDownAskPrice = marketDownAskPrice,
            venuePriceToBeat = venuePriceToBeat,
        )
}
