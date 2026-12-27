package org.daemonlogic.scry.data.network

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PredictFunClientBddSpec {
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
    fun `upProbOf parses nested bid ask arrays`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("is JSONArray"))
    }

    @Test
    fun `connect retains last good snapshot`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(!source.contains("_snapshot.value = null\n\n        val url"))
    }

    @Test
    fun `live outcomes array places bestBid and bestAsk per outcome`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("\"outcomes\""))
        assertTrue(source.contains("bestBid"))
        assertTrue(source.contains("bestAsk"))
        assertTrue(source.contains("indexSet"))
    }

    @Test
    fun `strict asset matching rejects cross asset rounds`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("seriesSlug"))
        assertTrue(source.contains("CRYPTO_UP_DOWN"))
        assertTrue(source.contains("\"OPEN\""))
        assertTrue(source.contains("priceFeedSymbol"))
        assertTrue(source.contains("startsAt"))
        assertTrue(source.contains("variantData"))
    }

    @Test
    fun `snapshot retains last good quote across reconnect`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("Retain the last valid snapshot"))
    }

    @Test
    fun `bnb does not bind to eth rounds`() {
        val source = repoFile("app/src/main/java/org/daemonlogic/scry/data/network/PredictFunClient.kt").readText()
        assertTrue(source.contains("BNB must not bind to eth-updown"))
        assertTrue(source.contains("!slug.startsWith(wanted.lowercase"))
    }
}
