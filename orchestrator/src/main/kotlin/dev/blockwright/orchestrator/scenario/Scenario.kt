package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/**
 * A scenario file, format v0 (`docs/scenarios.md`, `scenario-v0.schema.json`). [server] is optional because a run
 * argument can name the server instead.
 */
@Serializable
data class Scenario(
    val scenario: Int,
    val name: String,
    val server: ScenarioTarget? = null,
    val client: ScenarioClient = ScenarioClient(),
    val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val detectors: ScenarioDetectors = ScenarioDetectors(),
    val steps: List<ScenarioStep>,
    /** The named clients, in declaration order; empty for a scenario with the single [client]. */
    val clients: Map<String, ScenarioClient> = emptyMap(),
    /** The client each step is addressed to, by step index. */
    val stepClients: Map<Int, String> = emptyMap(),
) {
    /** The client that runs step [index]; null when the step names no declared client. */
    fun clientOf(index: Int): ScenarioClient? = if (clients.isEmpty()) client else stepClients[index]?.let(clients::get)

    companion object {
        const val FORMAT = 0
        const val DEFAULT_TIMEOUT_SECONDS = 300
    }
}
