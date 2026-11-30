package dev.blockwright.orchestrator.control

/** The orchestrator's outgoing side of one agent connection; both calls may come from any thread and keep their order. */
interface AgentChannel {
    fun send(text: String)

    fun close(code: Int, reason: String)
}
