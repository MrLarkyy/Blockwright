package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.VisibleEntities

/** What a request can do to the client. Called on the client thread only; a refusal throws [ControlFailure]. */
interface GameControl {
    val inWorld: Boolean

    fun currentScreen(id: Long): CurrentScreen

    fun playerState(id: Long): PlayerState

    fun loadedChunks(id: Long): LoadedChunks

    fun visibleEntities(request: GetVisibleEntities): VisibleEntities

    fun lookAt(request: LookAt)

    fun use()

    fun attack()

    fun chat(message: String)

    fun command(command: String)

    /** Starts the walk; [finished] gets its `done` or `error` later, on the client thread. */
    fun moveTo(request: MoveTo, finished: (ControlMessage) -> Unit)
}
