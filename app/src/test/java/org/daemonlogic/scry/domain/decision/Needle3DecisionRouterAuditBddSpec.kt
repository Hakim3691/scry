package org.daemonlogic.scry.domain.decision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Needle3DecisionRouterAuditBddSpec {
    private fun inputs() =
        decisionInputsFor(
            kinematicPct = 2.0,
            tsfmPct = 1.0,
            bidRatioPct = 60.0,
            confluenceConfidence = 0.7,
            regimeConfidence = 0.7,
            coneBreaches = 0,
            recentErrorPct = 0.1,
            dataAvailable = true,
        )

    @Test
    fun `mounted checkpoint with valid route uses AI decision engine`() {
        val answer = """{"function_calls":[{"name":"decide_long"}],"suppressed_calls":[],"confidence":0.85,"reasoning":"convergence","validation":{}}"""
        val bridge = FakeNeedle3Bridge(answer = answer)
        val engine = Needle3Engine(bridge)
        val router =
            Needle3DecisionRouter(
                engine = engine,
                weightsPathProvider = { "/tmp/needle3.cact" },
            )

        val state = router.router(inputs())

        assertEquals(DecisionState.LONG, state)
        assertEquals(DecisionSource.AI_DECISION_ENGINE, router.decisionSource)
        assertTrue(router.lastReason.contains("AI Decision Engine"))
    }

    @Test
    fun `missing checkpoint falls back to deterministic`() {
        val bridge = FakeNeedle3Bridge()
        val engine = Needle3Engine(bridge)
        val router =
            Needle3DecisionRouter(
                engine = engine,
                weightsPathProvider = { null },
            )

        val state = router.router(inputs())

        // Deterministic router returns NEUTRAL for this snapshot (no convergence gate).
        assertEquals(DecisionSource.DETERMINISTIC, router.decisionSource)
        assertTrue(router.lastReason.contains("no mounted checkpoint"))
    }

    @Test
    fun `engine unavailable falls back to deterministic`() {
        val bridge = FakeNeedle3Bridge(engineLinked = false)
        val engine = Needle3Engine(bridge)
        val router =
            Needle3DecisionRouter(
                engine = engine,
                weightsPathProvider = { "/tmp/needle3.cact" },
            )

        router.router(inputs())

        assertEquals(DecisionSource.DETERMINISTIC, router.decisionSource)
        assertTrue(router.lastReason.contains("could not run"))
    }

    @Test
    fun `low confidence falls back to deterministic`() {
        val answer = """{"function_calls":[{"name":"decide_long"}],"suppressed_calls":[],"confidence":0.5,"reasoning":"weak","validation":{}}"""
        val bridge = FakeNeedle3Bridge(answer = answer)
        val engine = Needle3Engine(bridge)
        val router =
            Needle3DecisionRouter(
                engine = engine,
                weightsPathProvider = { "/tmp/needle3.cact" },
            )

        router.router(inputs())

        assertEquals(DecisionSource.DETERMINISTIC, router.decisionSource)
        assertTrue(router.lastReason.contains("below the"))
    }

    @Test
    fun `malformed json falls back to deterministic`() {
        val bridge = FakeNeedle3Bridge(answer = "not json")
        val engine = Needle3Engine(bridge)
        val router =
            Needle3DecisionRouter(
                engine = engine,
                weightsPathProvider = { "/tmp/needle3.cact" },
            )

        router.router(inputs())

        assertEquals(DecisionSource.DETERMINISTIC, router.decisionSource)
    }
}
