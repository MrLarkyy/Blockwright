package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/** [client] names the client the step ran on, in a scenario with `clients`; a `sync` step has none. */
@Serializable
data class StepResult(
    val index: Int,
    val kind: String,
    val status: ResultStatus,
    val durationMs: Long,
    val message: String? = null,
    val client: String? = null,
)
