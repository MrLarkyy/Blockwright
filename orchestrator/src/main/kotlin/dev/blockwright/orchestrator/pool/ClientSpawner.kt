package dev.blockwright.orchestrator.pool

import dev.blockwright.orchestrator.control.AgentLink

fun interface ClientSpawner {
    /**
     * Starts the client [id] (blocking). [onLink] must be attached to the control link before the client starts and run on the
     * connection's thread when the link is welcomed, so no event the agent sends right after its hello is missed.
     */
    fun spawn(id: String, request: SpawnRequest, onLink: (AgentLink) -> Unit): PooledClient
}
