package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Attack or start breaking the target, as a left click does. */
@Serializable
@SerialName("attack")
data class Attack(override val id: Long) : AgentRequest
