package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The client is about to stop, for [reason] (the same text as the status line's). */
@Serializable
@SerialName("stopping")
data class Stopping(val reason: String) : AgentEvent
