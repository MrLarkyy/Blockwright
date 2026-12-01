package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Waits for an event of the session's stream whose fields equal [where]. */
@Serializable
@SerialName("wait_for")
data class WaitForStep(val event: String, val where: Map<String, String> = emptyMap(), val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS) : ScenarioStep {
    override val kind get() = "wait_for"
    override val texts get() = where.map { (field, value) -> "where.$field" to value }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 60
    }
}
