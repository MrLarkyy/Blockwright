package dev.blockwright.orchestrator.scenario

import dev.blockwright.protocol.message.CommandStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Runs a command as the player (`runCommand`); [expect] is the status it must answer with. */
@Serializable
@SerialName("command")
data class CommandStep(val command: String, val feedbackTicks: Int = DEFAULT_FEEDBACK_TICKS, val expect: CommandStatus? = null) : ScenarioStep {
    override val kind get() = "command"
    override val texts get() = listOf("command" to command)

    companion object {
        const val DEFAULT_FEEDBACK_TICKS = 20
    }
}
