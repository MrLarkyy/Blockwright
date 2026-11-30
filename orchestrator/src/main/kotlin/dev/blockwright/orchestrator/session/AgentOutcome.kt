package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.ErrorCode

/** How the agent answered one action or query. [Failed.message] is the agent's text, already cut. */
sealed interface AgentOutcome {
    data class Replied(val reply: AgentReply) : AgentOutcome

    data class Failed(val code: ErrorCode, val message: String) : AgentOutcome

    data object TimedOut : AgentOutcome
}
