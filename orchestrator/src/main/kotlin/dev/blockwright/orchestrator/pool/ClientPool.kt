package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.FailureText
import dev.blockwright.launcher.account.AccountException
import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.control.LinkClosed
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.Stopping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong

/**
 * Runs the clients: at most [PoolConfig.maxClients] at once (a slot is reserved before the blocking start and given back
 * once the client is stopped), each watched until it ends. A client ends exactly once, whatever comes first: release,
 * process exit, lost or closed link, a failed or timed out start, or unanswered health probes. The [ClientListener] hears
 * it before the client is stopped; blocking work runs on the pool's own threads, never on the caller's.
 */
class ClientPool(private val spawner: ClientSpawner, private val config: PoolConfig = PoolConfig()) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val entries = ConcurrentHashMap<String, PoolEntry>()
    private val probeIds = AtomicLong(PROBE_ID_BASE)
    private var counter = 0
    private var closed = false

    /** Reserves a slot and starts the client in the background; throws [PoolFullException] or [PoolClosedException]. */
    fun spawn(request: SpawnRequest, listener: ClientListener): ClientHandle {
        val entry = synchronized(lock) {
            if (closed) throw PoolClosedException()
            if (entries.size >= config.maxClients) throw PoolFullException(config.maxClients)
            PoolEntry("c${++counter}", listener).also { entries[it.id] = it }
        }
        entry.jobs += scope.launch { startDeadline(entry) }
        scope.launch { start(entry, request) }
        return ClientHandle(entry.id, entry.stopped, entry.launched)
    }

    /** Ends the client as released and stops it in the background; false for an unknown id, true again when repeated. */
    fun release(id: String): Boolean {
        val entry = entries[id] ?: return false
        finish(entry, ClientEnd(ClientEnd.Kind.RELEASED))
        return true
    }

    fun health(): List<ClientStatus> = entries.values.map { ClientStatus(it.id, it.health, it.pid) }

    /** Where the agent of client [id] writes its screenshots; null for an unknown or not yet started client. */
    fun screenshotDir(id: String): Path? = entries[id]?.launched?.getNow(null)?.screenshotDir

    /** Ends and stops every client, waits for them, then refuses further spawns. */
    override fun close() {
        synchronized(lock) { closed = true }
        val all = ArrayList(entries.values)
        all.forEach { finish(it, ClientEnd(ClientEnd.Kind.RELEASED, "the client pool was closed")) }
        CompletableFuture.allOf(*all.map { it.stopped }.toTypedArray()).join()
        scope.cancel()
    }

    private fun start(entry: PoolEntry, request: SpawnRequest) {
        val client = try {
            spawner.spawn(entry.id, request) { link -> linked(entry, link) }
        } catch (e: Exception) {
            entry.launched.complete(null)
            val key = if (e is AccountException) ClientEnd.ACCOUNT_REJECTED_KEY else null
            finish(entry, ClientEnd(ClientEnd.Kind.START_FAILED, FailureText.of(e) ?: e::class.simpleName, key))
            return
        }
        entry.pid = client.pid
        entry.launched.complete(client)
        client.exited.thenAccept { code -> finish(entry, ClientEnd(exitKind(entry), "the client exited with code ${code ?: "unknown"}")) }
    }

    private suspend fun startDeadline(entry: PoolEntry) {
        delay(config.startTimeout)
        if (!entry.joined) finish(entry, ClientEnd(ClientEnd.Kind.START_FAILED, "the client did not join within ${config.startTimeout}"))
    }

    private fun linked(entry: PoolEntry, link: AgentLink) {
        link.onEvent { event -> onEvent(entry, link, event) }
        link.closed.thenAccept { how -> finish(entry, closeEnd(entry, how)) }
        entry.listener.linked(link)
    }

    private fun onEvent(entry: PoolEntry, link: AgentLink, event: AgentEvent) {
        when (event) {
            is Joined -> if (!entry.joined) {
                entry.joined = true
                if (!entry.isEnded) entry.health = ClientHealth.HEALTHY
                entry.jobs += scope.launch { probe(entry, link) }
            }
            is Stopping -> entry.stopping = true
            is Disconnected -> if (!entry.joined) finish(entry, ClientEnd(ClientEnd.Kind.START_FAILED, event.reason, event.key))
            else -> Unit
        }
    }

    private suspend fun probe(entry: PoolEntry, link: AgentLink) {
        var misses = 0
        while (true) {
            delay(config.probeInterval)
            try {
                link.request(GetCurrentScreen(probeIds.incrementAndGet()), config.probeTimeout).await()
                misses = 0
                if (!entry.isEnded) entry.health = ClientHealth.HEALTHY
            } catch (_: TimeoutException) {
                if (!entry.isEnded) entry.health = ClientHealth.UNHEALTHY
                if (++misses >= config.probeFailures) {
                    finish(entry, ClientEnd(ClientEnd.Kind.UNRESPONSIVE, "no answer to $misses health probes in a row"))
                    return
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        }
    }

    private fun exitKind(entry: PoolEntry) = if (entry.stopping) ClientEnd.Kind.STOPPED else ClientEnd.Kind.CRASHED

    private fun closeEnd(entry: PoolEntry, how: LinkClosed): ClientEnd = when (how) {
        is LinkClosed.Clean -> ClientEnd(ClientEnd.Kind.STOPPED, how.reason)
        is LinkClosed.Aborted -> ClientEnd(exitKind(entry), how.cause?.message ?: "the agent connection was lost")
    }

    private fun finish(entry: PoolEntry, end: ClientEnd) {
        if (!entry.end()) return
        entry.health = ClientHealth.STOPPING
        entry.jobs.forEach { it.cancel() }
        try {
            entry.listener.ended(end)
        } catch (_: Exception) {
            // The owner's failure must not keep the client running.
        }
        scope.launch {
            try {
                entry.launched.await()?.let(::dispose)
            } finally {
                entries.remove(entry.id)
                entry.stopped.complete(Unit)
            }
        }
    }

    private fun dispose(client: PooledClient) {
        client.link.cancel(false)
        try {
            client.stop()
        } catch (_: Exception) {
            // Nothing more to do for a client that cannot be stopped; its shutdown hook is the backstop.
        }
    }

    private companion object {
        // Above any id a session hands out, so a probe never collides with a request on the same link.
        const val PROBE_ID_BASE = 1L shl 40
    }
}
