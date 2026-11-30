package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Ask for command completions of [text] (no leading `/`, may be empty); answered by [Suggestions]. */
@Serializable
@SerialName("suggest")
data class Suggest(override val id: Long, val text: String) : AgentRequest {
    init {
        MessageRules.prefix("text", text)
    }
}
