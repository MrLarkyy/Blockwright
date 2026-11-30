package dev.blockwright.orchestrator.pool

enum class ClientHealth(val wire: String) {
    STARTING("starting"),
    HEALTHY("healthy"),
    UNHEALTHY("unhealthy"),
    STOPPING("stopping"),
}
