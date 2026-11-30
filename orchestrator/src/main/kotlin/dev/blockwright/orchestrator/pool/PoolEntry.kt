package dev.blockwright.orchestrator.pool

import kotlinx.coroutines.Job
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** The pool's bookkeeping for one client; ends exactly once ([end]). */
internal class PoolEntry(val id: String, val listener: ClientListener) {
    @Volatile var health = ClientHealth.STARTING
    @Volatile var pid: Long? = null
    @Volatile var joined = false
    @Volatile var stopping = false

    /** The started client, or null when the launch failed; completes when the launch call returns. */
    val launched = CompletableFuture<PooledClient?>()
    val stopped = CompletableFuture<Unit>()
    val jobs = CopyOnWriteArrayList<Job>()
    private val ended = AtomicBoolean()

    val isEnded: Boolean get() = ended.get()

    /** True for the first caller only. */
    fun end(): Boolean = ended.compareAndSet(false, true)
}
