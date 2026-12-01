package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.LoadingScreenCause
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LoadingScreenDetectorTest {
    private val detector = LoadingScreenDetector()

    private fun loading(cause: LoadingScreenCause, previous: String? = null) =
        ApiEvent(7, ApiEventType.LOADING_SCREEN, "s", cause = cause.wire, dimension = "minecraft:overworld", previousDimension = previous)

    @Test
    fun `a reconnect is a finding with its fields`() {
        assertEquals(Finding("loading_screen", "reconnect", "minecraft:overworld", null, 7), detector.observe(loading(LoadingScreenCause.RECONNECT)))
    }

    @Test
    fun `a respawn is a finding`() {
        val finding = detector.observe(loading(LoadingScreenCause.RESPAWN, "minecraft:the_nether"))
        assertEquals("respawn", finding?.cause)
        assertEquals("minecraft:the_nether", finding?.previousDimension)
    }

    @Test
    fun `join, dimension change and death respawn are not findings`() {
        listOf(LoadingScreenCause.JOIN, LoadingScreenCause.DIMENSION_CHANGE, LoadingScreenCause.DEATH_RESPAWN).forEach {
            assertNull(detector.observe(loading(it)), it.wire)
        }
    }

    @Test
    fun `other events are not findings`() {
        ApiEventType.entries.filter { it != ApiEventType.LOADING_SCREEN }.forEach {
            assertNull(detector.observe(ApiEvent(1, it, "s", cause = "reconnect")), it.name)
        }
    }

    @Test
    fun `the detector names every cause the session can publish`() {
        val flagged = LoadingScreenCause.entries.filter { detector.observe(loading(it)) != null }.map { it.wire }
        assertEquals(listOf("reconnect", "respawn"), flagged)
    }
}
