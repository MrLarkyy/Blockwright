package dev.blockwright.orchestrator.control

import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import kotlinx.coroutines.channels.Channel

/** Hands frames to the one coroutine that writes the socket, so sends from any thread stay in order. */
internal class KtorAgentChannel(private val outbound: Channel<Frame>) : AgentChannel {
    override fun send(text: String) {
        outbound.trySend(Frame.Text(text))
    }

    override fun close(code: Int, reason: String) {
        outbound.trySend(Frame.Close(CloseReason(code.toShort(), reason.take(MAX_REASON))))
        outbound.close()
    }

    private companion object {
        const val MAX_REASON = 100
    }
}
