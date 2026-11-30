package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The orchestrator accepts the agent's [Hello]. */
@Serializable
@SerialName("welcome")
data class Welcome(val version: Int) : ControlMessage
