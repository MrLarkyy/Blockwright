package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Runs a command on the managed server's console; [expect] is `OK`, `FAILED` or `INVALID`. */
@Serializable
@SerialName("console")
data class ConsoleStep(val command: String, val expect: String? = null) : ScenarioStep {
    override val kind get() = "console"
    override val texts get() = listOf("command" to command)
    override val needsServer get() = true
}
