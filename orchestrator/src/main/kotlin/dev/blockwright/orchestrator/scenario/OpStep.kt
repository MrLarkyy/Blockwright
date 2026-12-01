package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Makes [name] an operator on the managed server; without a name, the session's player. */
@Serializable
@SerialName("op")
data class OpStep(val name: String? = null) : ScenarioStep {
    override val kind get() = "op"
    override val texts get() = listOfNotNull(name?.let { "name" to it })
    override val needsServer get() = true
}
