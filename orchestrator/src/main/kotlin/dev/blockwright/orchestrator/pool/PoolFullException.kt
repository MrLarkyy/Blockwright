package dev.blockwright.orchestrator.pool

class PoolFullException(val maxClients: Int) : IllegalStateException("all $maxClients clients are in use")
