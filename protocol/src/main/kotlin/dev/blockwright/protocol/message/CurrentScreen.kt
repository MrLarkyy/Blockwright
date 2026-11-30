package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** [screen] is the screen class's simple name; both fields are absent while no screen is open. */
@Serializable
@SerialName("current_screen")
data class CurrentScreen(override val id: Long, val screen: String? = null, val title: String? = null) : AgentReply
