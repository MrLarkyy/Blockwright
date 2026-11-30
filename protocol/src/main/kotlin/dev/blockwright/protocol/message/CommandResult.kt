package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The verdict on the [Command] with the same [id]; [feedback] holds at most 32 lines, in arrival order. */
@Serializable
@SerialName("command_result")
data class CommandResult(override val id: Long, val status: CommandStatus, val feedback: List<FeedbackLine> = emptyList()) : AgentReply {
    init {
        require(feedback.size <= MessageRules.MAX_FEEDBACK_LINES) { "feedback must have at most ${MessageRules.MAX_FEEDBACK_LINES} lines" }
    }
}
