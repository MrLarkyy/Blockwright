package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/**
 * What one named client came to. `error` is a client that could not be judged, `failed` one with a failed step or a
 * finding. [detectors] names the detectors that watched it.
 */
@Serializable
data class ClientResult(
    val name: String,
    val status: ResultStatus,
    val session: String? = null,
    val player: String? = null,
    val detectors: List<String> = emptyList(),
)
