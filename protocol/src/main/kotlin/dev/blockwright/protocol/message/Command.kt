package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Run a server command; [command] has no leading `/`. Answered by [CommandResult] once the server's feedback has
 * settled or [feedbackTicks] ticks have passed; 0 answers `sent` at once.
 */
@Serializable
@SerialName("command")
data class Command(override val id: Long, val command: String, val feedbackTicks: Int = DEFAULT_FEEDBACK_TICKS) : AgentRequest {
    init {
        MessageRules.text("command", command)
        require(feedbackTicks in 0..MAX_FEEDBACK_TICKS) { "feedbackTicks must be 0-$MAX_FEEDBACK_TICKS" }
    }

    companion object {
        const val DEFAULT_FEEDBACK_TICKS = 20
        const val MAX_FEEDBACK_TICKS = 200
    }
}
