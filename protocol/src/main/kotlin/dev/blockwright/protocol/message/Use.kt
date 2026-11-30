package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Use the held item or the targeted block, as a right click does. */
@Serializable
@SerialName("use")
data class Use(override val id: Long) : AgentRequest
