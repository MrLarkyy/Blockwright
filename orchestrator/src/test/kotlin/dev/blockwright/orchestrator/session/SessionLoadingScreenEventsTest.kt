package dev.blockwright.orchestrator.session

import dev.blockwright.orchestrator.api.ApiJson
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionLoadingScreenEventsTest {
    private val harness = SessionHarness()

    @AfterEach
    fun stop() = harness.close()

    @Test
    fun `login, respawn into another dimension and a second login become join, dimension change and reconnect`() {
        val running = harness.ready()
        harness.drain()
        running.agent.send(LevelLoading(LevelTrigger.LOGIN, OVERWORLD))
        running.agent.send(LevelLoading(LevelTrigger.RESPAWN, NETHER, OVERWORLD, false))
        running.agent.send(LevelLoading(LevelTrigger.LOGIN, NETHER))
        harness.next(ApiEventType.LOADING_SCREEN)
        harness.next(ApiEventType.LOADING_SCREEN)
        harness.next(ApiEventType.LOADING_SCREEN)

        val events = harness.service.events(running.session.id, 0).filter { it.type == ApiEventType.LOADING_SCREEN }
        assertEquals(listOf("join", "dimension_change", "reconnect"), events.map { it.cause })
        assertEquals(listOf(OVERWORLD, NETHER, NETHER), events.map { it.dimension })
        assertEquals(listOf(null, OVERWORLD, null), events.map { it.previousDimension })
        assertTrue(events.all { it.session == running.session.id })
    }

    @Test
    fun `a respawn in the same dimension is a death respawn when dead and a respawn when alive`() {
        val running = harness.ready()
        running.agent.send(LevelLoading(LevelTrigger.RESPAWN, OVERWORLD, OVERWORLD, true))
        running.agent.send(LevelLoading(LevelTrigger.RESPAWN, OVERWORLD, OVERWORLD, false))
        harness.next(ApiEventType.LOADING_SCREEN)
        harness.next(ApiEventType.LOADING_SCREEN)

        val events = harness.service.events(running.session.id, 0).filter { it.type == ApiEventType.LOADING_SCREEN }
        assertEquals(listOf("death_respawn", "respawn"), events.map { it.cause })
    }

    @Test
    fun `a respawn does not use up the first login`() {
        val running = harness.ready()
        running.agent.send(LevelLoading(LevelTrigger.RESPAWN, OVERWORLD, OVERWORLD, false))
        running.agent.send(LevelLoading(LevelTrigger.LOGIN, OVERWORLD))
        harness.next(ApiEventType.LOADING_SCREEN)
        harness.next(ApiEventType.LOADING_SCREEN)

        val events = harness.service.events(running.session.id, 0).filter { it.type == ApiEventType.LOADING_SCREEN }
        assertEquals(listOf("respawn", "join"), events.map { it.cause })
    }

    @Test
    fun `the JSON omits an absent previous dimension`() {
        val running = harness.ready()
        running.agent.send(LevelLoading(LevelTrigger.LOGIN, OVERWORLD))
        val event = harness.next(ApiEventType.LOADING_SCREEN)

        val json = ApiJson.format.encodeToString(ApiEvent.serializer(), event)
        assertTrue(json.contains(""""type":"loading_screen""""), json)
        assertTrue(json.contains(""""cause":"join""""), json)
        assertTrue(json.contains(""""dimension":"$OVERWORLD""""), json)
        assertFalse(json.contains("previousDimension"), json)
        assertNull(event.previousDimension)
    }

    private companion object {
        const val OVERWORLD = "minecraft:overworld"
        const val NETHER = "minecraft:the_nether"
    }
}
