package dev.blockwright.orchestrator.pool

data class ClientStatus(val id: String, val health: ClientHealth, val pid: Long?)
