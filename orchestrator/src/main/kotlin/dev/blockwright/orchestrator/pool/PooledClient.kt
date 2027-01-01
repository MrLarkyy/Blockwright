package dev.blockwright.orchestrator.pool

import dev.blockwright.orchestrator.control.AgentLink
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/** One started client as the pool sees it: its control link to come, its process exit and the way to stop it. */
interface PooledClient {
    val pid: Long?

    /** Completes with the agent's link once it said hello; cancelling it withdraws the launch's control token. */
    val link: CompletableFuture<AgentLink>

    /** Completes with the exit code (null if unknown) when the client process ends. */
    val exited: CompletableFuture<Int?>

    /** Where the client's agent writes the screenshots it takes; null for a client that cannot take any. */
    val screenshotDir: Path? get() = null

    /**
     * Writes the client's console log to [target] without its secrets; false for a client that has none. Complete
     * only after [stop]; throws [java.io.IOException] when it cannot be written.
     */
    fun keepLog(target: Path): Boolean = false

    /** Ends the client and frees what it holds; idempotent, may block. */
    fun stop()
}
