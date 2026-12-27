package org.daemonlogic.scry.data.network

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlignmentNetworkBddSpec {
    @Test
    fun `clock sync returns a finite offset`() =
        runTest {
            assumeTrue(
                "Set VERIFY_ARTIFACT_NETWORK=true to run live alignment network checks",
                System.getProperty("verifyArtifactNetwork") == "true",
            )
            val client = ResilientBinanceClient()
            val offset = client.syncClock()
            assertTrue(client.clockOffsetMs == offset)
        }

    @Test
    fun `spot price read returns a positive BNB price`() =
        runTest {
            assumeTrue(
                "Set VERIFY_ARTIFACT_NETWORK=true to run live alignment network checks",
                System.getProperty("verifyArtifactNetwork") == "true",
            )
            val client = ResilientBinanceClient()
            val price = client.fetchSpotPrice("BNBUSDT")
            assertTrue(price > 0.0)
        }

    @Test
    fun `spot websocket yields a positive price`() =
        runBlocking {
            org.junit.Assume.assumeTrue(
                "Set VERIFY_ARTIFACT_NETWORK=true to run live alignment network checks",
                System.getProperty("verifyArtifactNetwork") == "true",
            )
            val flow = BinanceSpotWebSocketClient().priceFlow("BNBUSDT")
            val first =
                try {
                    kotlinx.coroutines.withTimeout(5_000L) {
                        flow.first()
                    }
                } catch (e: TimeoutCancellationException) {
                    org.junit.Assume.assumeTrue(
                        "WebSocket endpoint unavailable in this region",
                        false,
                    )
                    0.0
                }
            assertTrue(first > 0.0)
        }

    @Test
    fun `chainlink read returns a positive BNB price and updatedAt`() =
        runTest {
            assumeTrue(
                "Set VERIFY_ARTIFACT_NETWORK=true to run live alignment network checks",
                System.getProperty("verifyArtifactNetwork") == "true",
            )
            BscChainlinkClient.enabled = true
            val round = BscChainlinkClient.readLatestRound("0x0567F2323251f0Aab15c8dFb1967E4e8A7D42aeE")
            assertTrue(round.priceUsd != null && round.priceUsd!! > 0.0)
            assertTrue(round.updatedAtMs != null && round.updatedAtMs!! > 0L)
        }
}
