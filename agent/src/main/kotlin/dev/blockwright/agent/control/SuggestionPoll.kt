package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Suggestions
import java.util.concurrent.CompletableFuture

/**
 * The one completion request in flight. The future may complete off the client thread (or only after the server
 * answered an `ask_server` suggestion), so it is only looked at in [tick]; after [maxTicks] the request is given up.
 */
class SuggestionPoll(private val maxTicks: Int = MAX_TICKS) {
    private class Pending(val id: Long, val future: CompletableFuture<Suggestions>, val finished: (ControlMessage) -> Unit) {
        var ticks = 0
    }

    private var pending: Pending? = null

    /** [lookup] runs only when nothing is in flight: asking the client for completions cancels its own pending request. */
    fun start(id: Long, finished: (ControlMessage) -> Unit, lookup: () -> CompletableFuture<Suggestions>) {
        if (pending != null) throw ControlFailure(ErrorCode.BUSY, "another suggest is waiting for its answer")
        pending = Pending(id, lookup(), finished)
    }

    fun tick(inWorld: Boolean) {
        val current = pending ?: return
        when {
            !inWorld -> end(current, ErrorMessage(ErrorCode.NOT_IN_WORLD, "the player left the world", current.id))
            current.future.isDone -> end(current, answer(current))
            ++current.ticks >= maxTicks -> end(current, ErrorMessage(ErrorCode.NO_ANSWER, "no suggestions within $maxTicks ticks", current.id))
        }
    }

    private fun answer(current: Pending): ControlMessage =
        if (current.future.isCompletedExceptionally || current.future.isCancelled) {
            ErrorMessage(ErrorCode.NO_ANSWER, "the suggestions could not be computed", current.id)
        } else {
            current.future.join()
        }

    private fun end(current: Pending, result: ControlMessage) {
        pending = null
        if (!current.future.isDone) current.future.cancel(true)
        current.finished(result)
    }

    companion object {
        const val MAX_TICKS = 100
    }
}
