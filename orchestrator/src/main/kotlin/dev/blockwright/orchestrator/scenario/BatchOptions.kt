package dev.blockwright.orchestrator.scenario

import java.nio.file.Path

/** How a batch runs its tests. [maxClients] and [maxMemoryMiB] bound what runs at the same time. */
data class BatchOptions(
    val maxMemoryMiB: Long,
    val repeat: Int = 1,
    val untilFailure: Boolean = false,
    val parallel: Int = 1,
    val maxClients: Int = DEFAULT_MAX_CLIENTS,
    val keepPassed: Boolean = false,
    val reportDir: Path? = null,
) {
    init {
        require(repeat in 1..MAX_REPEAT) { "repeat must be 1-$MAX_REPEAT" }
        require(parallel in 1..MAX_PARALLEL) { "parallel must be 1-$MAX_PARALLEL" }
        require(maxClients in 1..MAX_CLIENTS) { "max clients must be 1-$MAX_CLIENTS" }
        require(maxMemoryMiB >= 1) { "max memory must be at least 1 MiB" }
    }

    companion object {
        const val MAX_REPEAT = 1000
        const val MAX_PARALLEL = 16
        const val MAX_CLIENTS = 16
        const val DEFAULT_MAX_CLIENTS = 4
    }
}
