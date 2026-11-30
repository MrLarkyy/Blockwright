package dev.blockwright.orchestrator.pool

import dev.blockwright.orchestrator.control.AgentLink

/** The owner of one pooled client. Callbacks run on pool or connection threads and must not block. */
interface ClientListener {
    /** The agent's link is welcomed; attach event listeners here, no agent event was handled before. */
    fun linked(link: AgentLink)

    /** Called exactly once, before the client is stopped. */
    fun ended(end: ClientEnd)
}
