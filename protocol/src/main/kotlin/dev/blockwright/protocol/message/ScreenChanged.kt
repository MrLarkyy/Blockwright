package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("screen_changed")
data class ScreenChanged(val screen: String? = null) : AgentEvent
