package org.daemonlogic.scry.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictionViewModelBddSpec {
    @Test
    fun `select coin updates state`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        assertEquals("BTCUSDT", vm.uiState.value.selectedSymbol)
        vm.setHorizonFilter("1h")
        assertEquals("1h", vm.uiState.value.horizonFilter)
    }

    @Test
    fun `coin switch clears decision strip state`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.updateDecisionStripState("BTCUSDT", "15m", DecisionStripState(upPct = 42.0, downPct = 58.0, stakeUsd = 5.0, feeRate = 0.01))
        assertEquals(42.0, vm.decisionStripState("BTCUSDT", "15m").upPct, 1e-9)

        vm.selectCoin("ETHUSDT")
        assertEquals(DecisionStripState(), vm.decisionStripState("BTCUSDT", "15m"))
        assertEquals(DecisionStripState(), vm.decisionStripState("ETHUSDT", "15m"))
        assertEquals("ETHUSDT", vm.uiState.value.selectedSymbol)
    }

    @Test
    fun `decision strip state is keyed by symbol and horizon`() {
        val vm = PredictionViewModel()
        vm.selectCoin("BTCUSDT")
        vm.updateDecisionStripState("BTCUSDT", "15m", DecisionStripState(upPct = 1.0))
        vm.updateDecisionStripState("BTCUSDT", "1h", DecisionStripState(upPct = 2.0))
        assertEquals(1.0, vm.decisionStripState("BTCUSDT", "15m").upPct, 1e-9)
        assertEquals(2.0, vm.decisionStripState("BTCUSDT", "1h").upPct, 1e-9)
        assertEquals(0.0, vm.decisionStripState("BTCUSDT", "5m").upPct, 1e-9)
    }
}
