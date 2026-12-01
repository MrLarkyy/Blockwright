package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.Serializable

@Serializable
data class StepResult(val index: Int, val kind: String, val status: ResultStatus, val durationMs: Long, val message: String? = null)
