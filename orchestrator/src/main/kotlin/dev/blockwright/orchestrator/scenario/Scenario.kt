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
) {
    companion object {
        const val FORMAT = 0
        const val DEFAULT_TIMEOUT_SECONDS = 300
    }
}
