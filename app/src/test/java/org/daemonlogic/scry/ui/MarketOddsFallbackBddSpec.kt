package org.daemonlogic.scry.ui

import org.daemonlogic.scry.domain.resolveObservedMarketOdds
import org.daemonlogic.scry.ui.components.resolveDecisionStripMarketOdds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MarketOddsFallbackBddSpec {
    private fun repoFile(relativePath: String): File {
        var directory: File? = File("").absoluteFile
        while (directory != null) {
            if (File(directory, "settings.gradle.kts").isFile) {
                val file = File(directory, relativePath)
                if (!file.exists()) throw AssertionError("Missing repository file: $relativePath")
                return file
            }
            directory = directory.parentFile
        }
        throw AssertionError("Could not locate the repository root")
    }

    @Test
    fun `valid live snapshot wins over stored row quote`() {
        val (up, down) =
            resolveDecisionStripMarketOdds(
                marketImpliedUpProb = 0.61,
                marketImpliedDownProb = 0.39,
                marketYesAskPrice = 0.44,
            )
        assertEquals(0.61, up!!, 0.0001)
        assertEquals(0.39, down!!, 0.0001)
    }

    @Test
    fun `degraded fetch error without live snapshot uses last recorded non synthetic quote`() {
        val (up, down) =
            resolveDecisionStripMarketOdds(
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
                marketYesAskPrice = 0.44,
            )
        assertEquals(0.44, up!!, 0.0001)
        assertEquals(0.56, down!!, 0.0001)
    }

    @Test
    fun `degraded fetch error without any quote stays unbound instead of 52 48`() {
        val (up, down) =
            resolveDecisionStripMarketOdds(
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
                marketYesAskPrice = null,
            )
        assertNull(up)
        assertNull(down)
        assertFalse(up == 0.52 && down == 0.48)
    }

    @Test
    fun `genuine observed 0_52 ask is allowed as real market odds`() {
        val (up, down) =
            resolveDecisionStripMarketOdds(
                marketImpliedUpProb = null,
                marketImpliedDownProb = null,
                marketYesAskPrice = 0.52,
            )
        assertEquals(0.52, up!!, 0.0001)
        assertEquals(0.48, down!!, 0.0001)
    }

    @Test
    fun `out of range market odds are treated as missing`() {
        val (up, down) = resolveObservedMarketOdds(1.4, -0.2)
        assertNull(up)
        assertNull(down)
        assertNull(resolveObservedMarketOdds(Double.NaN, null).first)
    }

    @Test
    fun `decision strip keeps fetch error label visible`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/ui/components/DecisionStrip.kt").readText()
        assertTrue(source.contains("val marketLabel = if (marketConnected) \"LIVE\" else marketStatusLabel(marketStatus)"))
        assertTrue(source.contains("Market: \$marketLabel"))
    }
}
