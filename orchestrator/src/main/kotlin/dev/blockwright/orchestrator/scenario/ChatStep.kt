package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Sends a chat line as the player (`sendChat`). */
@Serializable
@SerialName("chat")
data class ChatStep(val message: String) : ScenarioStep {
    override val kind get() = "chat"
    override val texts get() = listOf("message" to message)
}
