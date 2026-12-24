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
}
