package dev.blockwright.agent.control

import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger

/** Turns the facts of a login or respawn packet into the event; the dimension ids are the server's and are cut. */
object LevelLoadReporter {
    const val MAX_DIMENSION_CHARS = 128

    fun login(dimension: String): LevelLoading = LevelLoading(LevelTrigger.LOGIN, cut(dimension))

    /** [previous] is the dimension of the player the packet replaces, null when there is none. */
    fun respawn(dimension: String, previous: String?, dead: Boolean): LevelLoading =
        LevelLoading(LevelTrigger.RESPAWN, cut(dimension), previous?.let(::cut), dead)

    private fun cut(id: String) = ControlText.cap(id, MAX_DIMENSION_CHARS)
}
