package dev.blockwright.orchestrator.pool

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Limits and health probing of the client pool. */
data class PoolConfig(
    val maxClients: Int = 4,
    val startTimeout: Duration = 180.seconds,
    val probeInterval: Duration = 15.seconds,
    val probeTimeout: Duration = 10.seconds,
    val probeFailures: Int = 2,
) {
    init {
        require(maxClients >= 1) { "maxClients must be at least 1" }
        require(probeFailures >= 1) { "probeFailures must be at least 1" }
        require(startTimeout.isPositive() && probeInterval.isPositive() && probeTimeout.isPositive()) { "durations must be positive" }
    }
}
