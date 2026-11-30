package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** Agent to orchestrator, unprompted. */
@Serializable
sealed interface AgentEvent : ControlMessage
