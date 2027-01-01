package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

/**
 * A defect a [Detector] saw; [step] is the index of the step that was running, absent before the first step. [client]
 * names the client it was seen on, in a scenario with `clients`.
 */
@Serializable
data class Finding(
    val detector: String,
    val cause: String,
    val dimension: String? = null,
    val previousDimension: String? = null,
    val seq: Long,
    val step: Int? = null,
    val client: String? = null,
)
