package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Send a chat line (never a command: a leading `/` is refused). */
@Serializable
@SerialName("chat")
data class Chat(override val id: Long, val message: String) : AgentRequest {
    init {
        MessageRules.text("message", message)
    }
}
