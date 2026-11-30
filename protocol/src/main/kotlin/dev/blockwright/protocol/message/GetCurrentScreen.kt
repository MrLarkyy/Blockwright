package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("get_current_screen")
data class GetCurrentScreen(override val id: Long) : AgentRequest
