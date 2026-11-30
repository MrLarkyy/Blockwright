package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A system (non-chat, non-overlay) message the client received; [key] is its first translation key. */
@Serializable
@SerialName("system_message")
data class SystemMessage(val text: String, val key: String? = null) : AgentEvent {
    init {
        MessageRules.feedbackText("text", text)
        key?.let { MessageRules.feedbackText("key", it) }
    }
}
