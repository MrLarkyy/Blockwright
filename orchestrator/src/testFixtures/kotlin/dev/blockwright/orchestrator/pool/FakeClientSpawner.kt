package dev.blockwright.orchestrator.pool

import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.AgentLink
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Spawns [FakeClient]s on a real [AgentEndpoint], following the real spawner's order: expect, listen, then start. */
class FakeClientSpawner(private val endpoint: AgentEndpoint, private val screenshotRoot: Path? = null) : ClientSpawner {
    private val started = LinkedBlockingQueue<FakeClient>()
    private val all = CopyOnWriteArrayList<FakeClient>()

    /** Every request this spawner was asked to start, in order. */
    val requests = CopyOnWriteArrayList<SpawnRequest>()

    /** While set, a start blocks until it is counted down. */
    @Volatile var gate: CountDownLatch? = null

    /** While set, stopping a client blocks until it is counted down. */
    @Volatile var stopGate: CountDownLatch? = null

    /** While set, a start fails with it, after the control token was issued. */
    @Volatile var failure: Exception? = null

    /** The console log of every client started while it is set. */
    @Volatile var console: String? = null

    override fun spawn(id: String, request: SpawnRequest, onLink: (AgentLink) -> Unit): PooledClient {
        requests += request
        val (control, link) = endpoint.expect()
        link.thenAccept(onLink)
        gate?.await()
        failure?.let {
            link.completeExceptionally(it)
            throw it
        }
        return FakeClient(link, control, screenshotRoot?.resolve(id), request.username) { stopGate }.also {
            it.console = console
            all += it
            started += it
        }
    }

    /** The next client that was started. */
    fun next(): FakeClient = checkNotNull(started.poll(WAIT_SECONDS, TimeUnit.SECONDS)) { "no client was started within $WAIT_SECONDS s" }

    /** The next client that was started with [username]; the others stay for later calls. Clients start in no fixed order. */
    fun next(username: String): FakeClient {
        val others = mutableListOf<FakeClient>()
        try {
            while (true) {
                val client = next()
                if (client.username == username) return client
                others += client
            }
        } finally {
            started += others
        }
    }

    fun disconnectAgents() = all.forEach { it.disconnectAgents() }

    private companion object {
        const val WAIT_SECONDS = 10L
    }
}
