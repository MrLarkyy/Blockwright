package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.ResolvedVersion
import dev.blockwright.orchestrator.control.AgentLink

/**
 * Defers [resolve] (which may need the network) to the first spawn so the API starts offline. A resolution that
 * succeeded is kept; one that failed propagates to that spawn and is tried again by the next.
 */
class ResolvingClientSpawner(
    private val resolve: () -> ResolvedVersion,
    private val spawnerFor: (ResolvedVersion) -> ClientSpawner,
) : ClientSpawner {
    private var delegate: ClientSpawner? = null

    override fun spawn(id: String, request: SpawnRequest, onLink: (AgentLink) -> Unit): PooledClient =
        delegate().spawn(id, request, onLink)

    @Synchronized
    private fun delegate(): ClientSpawner = delegate ?: spawnerFor(resolve()).also { delegate = it }
}
