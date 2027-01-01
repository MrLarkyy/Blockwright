package dev.blockwright.orchestrator.scenario

import java.nio.file.Path

/**
 * What a batch keeps of one run of the test [test]; [run] counts from 1. [message] is the first failure, [evidence] the
 * directory holding the run's reports, if they were kept.
 */
data class RunEntry(
    val test: String,
    val run: Int,
    val status: ResultStatus,
    val durationMs: Long,
    val message: String? = null,
    val evidence: Path? = null,
    val logs: List<KeptLog> = emptyList(),
)
