package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * What a run came to (`result.json`). `failed` is a step that did not hold or a [Finding]; `error` is a run that could
 * not judge (timeout, lost client, lost event stream, server failure), with the reason in [error]. [detectors] names
 * the detectors that watched the run. [images] lists the screenshots written, whatever the status. A scenario with
 * `clients` has [clients] instead of [session] and [player].
 */
@Serializable
data class ScenarioResult(
    val scenario: String,
    val status: ResultStatus,
    val startedAt: String,
    val durationMs: Long,
    val session: String? = null,
    val player: String? = null,
    val detectors: List<String> = emptyList(),
    val steps: List<StepResult> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val error: String? = null,
    val images: List<ScenarioImage> = emptyList(),
    val clients: List<ClientResult>? = null,
    /** Names local files, so it is no part of `result.json`. */
    @Transient val logs: List<KeptLog> = emptyList(),
)
