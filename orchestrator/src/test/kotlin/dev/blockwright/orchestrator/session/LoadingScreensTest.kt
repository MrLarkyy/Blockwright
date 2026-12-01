package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LoadingScreensTest {
    private val overworld = "minecraft:overworld"
    private val nether = "minecraft:the_nether"

    private fun login() = LevelLoading(LevelTrigger.LOGIN, overworld)

    private fun respawn(dimension: String, previous: String?, dead: Boolean) = LevelLoading(LevelTrigger.RESPAWN, dimension, previous, dead)

    @Test
    fun `the first login of a session is a join`() {
        assertEquals(LoadingScreenCause.JOIN, LoadingScreens.cause(login(), firstLoginSeen = false))
    }

    @Test
    fun `a login after the first is a reconnect`() {
        assertEquals(LoadingScreenCause.RECONNECT, LoadingScreens.cause(login(), firstLoginSeen = true))
    }

    @Test
    fun `a respawn into another dimension is a dimension change, dead or not`() {
        assertEquals(LoadingScreenCause.DIMENSION_CHANGE, LoadingScreens.cause(respawn(nether, overworld, false), firstLoginSeen = true))
        assertEquals(LoadingScreenCause.DIMENSION_CHANGE, LoadingScreens.cause(respawn(nether, overworld, true), firstLoginSeen = true))
    }

    @Test
    fun `a respawn in the same dimension is a death respawn when dead and a respawn when alive`() {
        assertEquals(LoadingScreenCause.DEATH_RESPAWN, LoadingScreens.cause(respawn(overworld, overworld, true), firstLoginSeen = true))
        assertEquals(LoadingScreenCause.RESPAWN, LoadingScreens.cause(respawn(overworld, overworld, false), firstLoginSeen = true))
    }

    @Test
    fun `a respawn without a known previous dimension is not a dimension change`() {
        assertEquals(LoadingScreenCause.RESPAWN, LoadingScreens.cause(respawn(overworld, null, false), firstLoginSeen = true))
    }

    @Test
    fun `the first-login flag is taken once per session`() {
        val session = SessionHarness().use { it.create() }
        assertEquals(true, session.markFirstLogin())
        assertEquals(false, session.markFirstLogin())
    }

    @Test
    fun `the wire names are the five documented causes`() {
        assertEquals(
            listOf("join", "reconnect", "respawn", "death_respawn", "dimension_change"),
            LoadingScreenCause.entries.map { it.wire },
        )
    }
}
