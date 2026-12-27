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
