package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** Orchestrator to agent; the reply carries the same [id]. */
@Serializable
sealed interface AgentRequest : ControlMessage {
    val id: Long
}
