package dev.blockwright.agent.control

/** What the transport reports about the incoming side; called one at a time, on the transport's thread. */
interface ControlHandler {
    fun onOpen()

    fun onFrame(text: String)

    /** A text frame beyond the size cap was dropped. */
    fun onTooLarge()

    fun onBinary()

    fun onClosed(code: Int, reason: String)

    /** The connection could not be made or broke; before [onOpen] it is the connect failure. */
    fun onFailure(cause: Throwable)
}
