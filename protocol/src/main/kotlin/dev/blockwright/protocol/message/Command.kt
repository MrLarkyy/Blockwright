package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Run a server command; [command] has no leading `/`. */
@Serializable
@SerialName("command")
data class Command(override val id: Long, val command: String) : AgentRequest {
    init {
        MessageRules.text("command", command)
    }
}
