package dev.blockwright.agent.control

import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage

/**
 * The span in which a command's feedback is collected: it closes [settleTicks] ticks after the last message once one
 * came, or when `feedbackTicks` ticks have passed. One window at a time. Client thread only; every message received
 * meanwhile belongs to the command, whoever sent it.
 */
class CommandWindow(private val settleTicks: Int = SETTLE_TICKS) {
    private class Pending(val request: Command, val rootInTree: Boolean, val finished: (ControlMessage) -> Unit) {
        val lines = mutableListOf<SystemLine>()
        var elapsed = 0
        var quiet = 0
    }

    private var pending: Pending? = null

    val isOpen: Boolean get() = pending != null

    /** Opens the window, then calls [send]; a command asking for no feedback is answered `sent` after [send] and opens none. */
    fun run(request: Command, rootInTree: Boolean, send: () -> Unit, finished: (ControlMessage) -> Unit) {
        if (request.feedbackTicks == 0) {
            send()
            finished(CommandResult(request.id, CommandStatus.SENT))
            return
        }
        if (pending != null) throw ControlFailure(ErrorCode.BUSY, "another command is waiting for its feedback")
        pending = Pending(request, rootInTree, finished)
        try {
            send()
        } catch (e: RuntimeException) {
            pending = null
            throw e
        }
    }

    fun onMessage(line: SystemLine) {
        val current = pending ?: return
        if (current.lines.size < MAX_KEPT) current.lines += line
        current.quiet = 0
    }

    fun tick(inWorld: Boolean) {
        val current = pending ?: return
        if (!inWorld) {
            pending = null
            current.finished(ErrorMessage(ErrorCode.NOT_IN_WORLD, "the player left the world", current.request.id))
            return
        }
        current.elapsed++
        current.quiet++
        val settled = current.lines.isNotEmpty() && current.quiet >= settleTicks
        if (settled || current.elapsed >= current.request.feedbackTicks) {
            pending = null
            current.finished(CommandFeedback.result(current.request.id, current.rootInTree, current.lines))
        }
    }

    companion object {
        const val SETTLE_TICKS = 5
        private const val MAX_KEPT = 64
    }
}
