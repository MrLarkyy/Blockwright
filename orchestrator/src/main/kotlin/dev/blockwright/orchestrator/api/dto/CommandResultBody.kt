package dev.blockwright.orchestrator.api.dto

import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.FeedbackLine
import kotlinx.serialization.Serializable

/** The answer of `runCommand`: `result` stays `done` for older clients, [status] is the server's verdict. */
@Serializable
data class CommandResultBody(val result: String, val status: CommandStatus, val feedback: List<FeedbackLine>) {
    companion object {
        fun of(reply: CommandResult) = CommandResultBody(ActionResultBody.DONE.result, reply.status, reply.feedback)
    }
}
