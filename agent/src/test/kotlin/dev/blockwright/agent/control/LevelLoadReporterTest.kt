package dev.blockwright.agent.control

import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LevelLoadReporterTest {
    private val overworld = "minecraft:overworld"
    private val nether = "minecraft:the_nether"

    @Test
    fun `a login reports the dimension entered and no previous one`() {
        assertEquals(LevelLoading(LevelTrigger.LOGIN, overworld), LevelLoadReporter.login(overworld))
    }

    @Test
    fun `a respawn in the same dimension while alive keeps both ids`() {
        assertEquals(LevelLoading(LevelTrigger.RESPAWN, overworld, overworld, false), LevelLoadReporter.respawn(overworld, overworld, false))
    }

    @Test
    fun `a respawn after death is marked dead`() {
        assertEquals(LevelLoading(LevelTrigger.RESPAWN, overworld, overworld, true), LevelLoadReporter.respawn(overworld, overworld, true))
    }

    @Test
    fun `a respawn into another dimension names the one left`() {
        assertEquals(LevelLoading(LevelTrigger.RESPAWN, nether, overworld, false), LevelLoadReporter.respawn(nether, overworld, false))
    }

    @Test
    fun `a respawn without a current player has no previous dimension`() {
        assertEquals(LevelLoading(LevelTrigger.RESPAWN, overworld), LevelLoadReporter.respawn(overworld, null, false))
    }

    @Test
    fun `ids longer than the protocol allows are cut`() {
        val long = "x".repeat(LevelLoadReporter.MAX_DIMENSION_CHARS + 50)
        val event = LevelLoadReporter.respawn(long, long, false)
        assertEquals(LevelLoadReporter.MAX_DIMENSION_CHARS, event.dimension.length)
        assertEquals(LevelLoadReporter.MAX_DIMENSION_CHARS, event.previousDimension?.length)
        assertEquals(LevelLoadReporter.MAX_DIMENSION_CHARS, LevelLoadReporter.login(long).dimension.length)
    }
}
