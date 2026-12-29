package org.daemonlogic.scry.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BaseAssetSymbolBddSpec {
    @Test
    fun `strips supported quote suffixes`() {
        assertEquals("BTC", baseAssetSymbol("BTCUSDT"))
        assertEquals("ETH", baseAssetSymbol("ETHUSDC"))
        assertEquals("BNB", baseAssetSymbol("BNBBUSD"))
        assertEquals("SOL", baseAssetSymbol("SOLFDUSD"))
        assertEquals("XRP", baseAssetSymbol("XRP"))
    }
}
