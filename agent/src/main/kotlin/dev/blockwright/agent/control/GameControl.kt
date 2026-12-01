package dev.blockwright.agent.control

import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.VisibleEntities

/** What a request can do to the client. Called on the client thread only; a refusal throws [ControlFailure]. */
interface GameControl {
    val inWorld: Boolean

    /** False outside the snapshot profile: a screenshot request is then answered `unsupported`, in or out of a world. */
    val canScreenshot: Boolean

    fun currentScreen(id: Long): CurrentScreen

    fun playerState(id: Long): PlayerState

    fun loadedChunks(id: Long): LoadedChunks

    fun visibleEntities(request: GetVisibleEntities): VisibleEntities

    fun lookAt(request: LookAt)

    fun use()

    fun attack()

    fun chat(message: String)

    /** Sends the command; [finished] gets its `command_result` or `error` once the feedback settled, on the client thread. */
    fun command(request: Command, finished: (ControlMessage) -> Unit)

    /** Starts the completion; [finished] gets its `suggestions` or `error` later, on the client thread. */
    fun suggest(request: Suggest, finished: (ControlMessage) -> Unit)

    /** A non-overlay system message arrived: it belongs to the command whose window is open. */
    fun systemMessage(line: SystemLine)

    /** Start of every drain, before the requests: closes windows and polls waiting answers. */
    fun tick()

    /** Starts the walk; [finished] gets its `done` or `error` later, on the client thread. */
    fun moveTo(request: MoveTo, finished: (ControlMessage) -> Unit)

    /** Starts the capture; [finished] gets its `screenshot_taken` or `error` later, from any thread. */
    fun screenshot(request: Screenshot, finished: (ControlMessage) -> Unit)
}
