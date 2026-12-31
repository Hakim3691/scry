package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpotEndpointMigrationBddSpec {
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

    private fun read(path: String): String = repoFile(path).readText()

    @Test
    fun `ResilientBinanceClient uses Spot depth and aggTrades endpoints`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/ResilientBinanceClient.kt")
        assertTrue(src.contains("/api/v3/depth"))
        assertTrue(src.contains("/api/v3/aggTrades"))
        assertTrue(!src.contains("/fapi/"))
        assertTrue(!src.contains("fapi.binance.com"))
    }

    @Test
    fun `BinanceProvider uses Spot klines and ticker endpoints`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/BinanceProvider.kt")
        assertTrue(src.contains("/api/v3/klines"))
        assertTrue(src.contains("/api/v3/ticker/24hr"))
        assertTrue(!src.contains("/fapi/"))
    }

    @Test
    fun `AlphaPulseRepository contains no Futures endpoints`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/repository/AlphaPulseRepository.kt")
        assertTrue(!src.contains("/fapi/"))
    }

    @Test
    fun `BinanceWebSocketManager uses the Spot stream endpoint`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/BinanceWebSocketManager.kt")
        assertTrue(src.contains("stream.binance.com:9443"))
        assertTrue(!src.contains("fstream.binance.com"))
    }

    @Test
    fun `BscChainlinkClient stays disabled by default`() {
        val src = read("app/src/main/java/org/daemonlogic/scry/data/network/BscChainlinkClient.kt")
        assertTrue(src.contains("var enabled: Boolean = false"))
    }

    @Test
    fun `alignment exposes explicit provenance and frozen historical staleness`() {
        val alignment = read("app/src/main/java/org/daemonlogic/scry/domain/alignment/AlignPredictionToSpot.kt")
        assertTrue(alignment.contains("enum class BasisProvenance"))
        assertTrue(alignment.contains("LIVE_ORACLE"))
        assertTrue(alignment.contains("SNAPSHOT_BASIS"))
        assertTrue(alignment.contains("val provenance: BasisProvenance"))
        assertTrue(alignment.contains("frozenAtMs: Long? = null"))
        val screen = read("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt")
        assertTrue(screen.contains("frozenAtMs = if (lockedRowMatches)"))
        assertTrue(screen.contains("freezeReferenceMs()"))
    }

    @Test
    fun `historical lock clears live market quotes and readout badges show row provenance`() {
        val screen = read("app/src/main/java/org/daemonlogic/scry/ui/screens/PredictionScreen.kt")
        assertTrue(screen.contains("clearPredictionMarket("))
        assertTrue(screen.contains("\"historical_locked\""))
        assertTrue(screen.contains("rowBindingLabel = headerRowBinding"))
        assertTrue(screen.contains("rowBindingLabel = chartBindingLabel"))
        assertTrue(screen.contains("rowBindingLabel = selectedRow?.let"))
        val header = read("app/src/main/java/org/daemonlogic/scry/ui/components/HeaderStrip.kt")
        assertTrue(header.contains("rowBindingLabel: String? = null"))
        val readout = read("app/src/main/java/org/daemonlogic/scry/ui/components/SelectedPointReadout.kt")
        assertTrue(readout.contains("enum class ReadoutProvenance"))
        assertTrue(readout.contains("resolveReadoutValues"))
        assertTrue(readout.contains("if (targetTimestamp > 0L)"))
        val copy = read("app/src/main/java/org/daemonlogic/scry/ui/components/MarketStatusCopy.kt")
        assertTrue(copy.contains("High basis risk \\u2014 no trade"))
        assertTrue(copy.contains("Basis unavailable \\u2014 no trade"))
        assertTrue(copy.contains("Basis delayed \\u2014 no trade"))
    }

    @Test
    fun `no tracked main source uses Futures endpoints or streams`() {
        val files = mutableListOf<File>()

        fun walk(dir: File) {
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) {
                    walk(f)
                } else if (f.extension == "kt") {
                    files += f
                }
            }
        }
        walk(repoFile("app/src/main"))
        val bad =
            files.filter { file ->
                val text = file.readText()
                text.contains("/fapi/") || text.contains("fstream.binance.com")
            }
        assertTrue("Futures references remain: ${bad.map { it.name }}", bad.isEmpty())
    }
}
