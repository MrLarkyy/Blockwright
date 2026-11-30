package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** Agent to orchestrator, the answer to the request with the same [id]. */
@Serializable
sealed interface AgentReply : ControlMessage {
    val id: Long
}
