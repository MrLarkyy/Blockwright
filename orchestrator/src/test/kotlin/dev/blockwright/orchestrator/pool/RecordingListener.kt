package dev.blockwright.orchestrator.pool

import dev.blockwright.orchestrator.control.AgentLink
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RecordingListener : ClientListener {
    private val linked = CompletableFuture<AgentLink>()
    private val ended = CompletableFuture<ClientEnd>()
    val endCount = AtomicInteger()

    override fun linked(link: AgentLink) {
        linked.complete(link)
    }

    override fun ended(end: ClientEnd) {
        endCount.incrementAndGet()
        ended.complete(end)
    }

    val isEnded: Boolean get() = ended.isDone

    fun awaitLink(): AgentLink = linked.get(WAIT_SECONDS, TimeUnit.SECONDS)

    fun awaitEnd(): ClientEnd = ended.get(WAIT_SECONDS, TimeUnit.SECONDS)

    private companion object {
        const val WAIT_SECONDS = 10L
    }
}
