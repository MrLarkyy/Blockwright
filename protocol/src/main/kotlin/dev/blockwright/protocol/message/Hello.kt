package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The agent's first message. */
@Serializable
@SerialName("hello")
data class Hello(val version: Int, val agentVersion: String, val minecraftVersion: String, val profile: String) : ControlMessage
