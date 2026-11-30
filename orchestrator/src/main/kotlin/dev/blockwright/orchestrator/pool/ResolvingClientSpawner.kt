package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.ResolvedVersion
import dev.blockwright.orchestrator.control.AgentLink

/**
 * Defers [resolve] (which may need the network) to the first spawn so the API starts offline. A resolution that
 * succeeded is kept; one that failed propagates to that spawn and is tried again by the next. After [close] no spawn
 * starts or finishes: closing never waits for a resolution that is under way, it only stops it from being used.
 */
class ResolvingClientSpawner(
    private val resolve: () -> ResolvedVersion,
    private val spawnerFor: (ResolvedVersion) -> ClientSpawner,
) : ClientSpawner, AutoCloseable {
    @Volatile
    private var closed = false
    private var delegate: ClientSpawner? = null

    override fun spawn(id: String, request: SpawnRequest, onLink: (AgentLink) -> Unit): PooledClient {
        val spawner = delegate()
        check(!closed) { CLOSED }
        return spawner.spawn(id, request, onLink)
    }

    override fun close() {
        closed = true
    }

    @Synchronized
    private fun delegate(): ClientSpawner {
        check(!closed) { CLOSED }
        val ready = delegate ?: spawnerFor(resolve()).also { delegate = it }
        check(!closed) { CLOSED }
        return ready
    }

    private companion object {
        const val CLOSED = "the spawner is closed"
    }
}
