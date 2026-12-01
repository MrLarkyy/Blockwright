package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** One step of a scenario. In a file a step is a map with one key, the step's [kind]; the loader turns it into the polymorphic form. */
@Serializable
sealed interface ScenarioStep {
    /** The key the step has in a scenario file. */
    val kind: String

    /** The string arguments that may hold placeholders, by field name. */
    val texts: List<Pair<String, String>> get() = emptyList()

    /** True when the step drives the managed Paper server. */
    val needsServer: Boolean get() = false
}
