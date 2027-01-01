package dev.blockwright.orchestrator.pool

import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/** A reserved pool slot; [stopped] completes once the client is stopped and the slot is free again. */
class ClientHandle(val id: String, val stopped: CompletableFuture<Unit>, private val launched: CompletableFuture<PooledClient?>) {
    /** False while a client is still starting and when none could be started. */
    internal val hasClient: Boolean get() = launched.getNow(null) != null

    /** [PooledClient.keepLog] of this slot's client, also after the slot was freed; false when none was started. */
    fun keepLog(target: Path): Boolean = launched.getNow(null)?.keepLog(target) == true
}
