package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The outcome of a run or of one step; a run is never [SKIPPED]. */
@Serializable
enum class ResultStatus {
    @SerialName("passed") PASSED,
    @SerialName("failed") FAILED,
    @SerialName("error") ERROR,
    @SerialName("skipped") SKIPPED,
}
