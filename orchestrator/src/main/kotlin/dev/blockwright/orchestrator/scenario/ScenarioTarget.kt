package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** The server the client joins. */
@Serializable
data class ScenarioTarget(val host: String, val port: Int)
