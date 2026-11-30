package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("disconnected")
data class Disconnected(val reason: String, val key: String? = null) : AgentEvent
