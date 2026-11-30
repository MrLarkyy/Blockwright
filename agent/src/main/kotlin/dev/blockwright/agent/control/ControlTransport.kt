package dev.blockwright.agent.control

/** The outgoing side of the control channel. Both calls may come from any thread and keep their order. */
interface ControlTransport {
    fun send(text: String)

    fun close(code: Int, reason: String)
}
