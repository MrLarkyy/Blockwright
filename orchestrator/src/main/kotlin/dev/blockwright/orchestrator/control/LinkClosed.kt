package dev.blockwright.orchestrator.control

/** How an [AgentLink] ended: [Clean] after a close frame (the agent stopping, or this side closing), [Aborted] without one. */
sealed interface LinkClosed {
    data class Clean(val code: Int, val reason: String) : LinkClosed

    data class Aborted(val cause: Throwable?) : LinkClosed
}
