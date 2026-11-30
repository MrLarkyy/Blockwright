package dev.blockwright.orchestrator.control

import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import io.ktor.websocket.CloseReason
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Runs one accepted connection: handshake, then every frame to the [AgentLink] until the socket ends. */
internal class AgentSocket(private val handshake: AgentHandshake, private val expectation: Expectation) {
    suspend fun serve(session: DefaultWebSocketSession) {
        val outbound = Channel<Frame>(Channel.UNLIMITED)
        val channel = KtorAgentChannel(outbound)
        val writer = session.launch { for (frame in outbound) session.outgoing.send(frame) }
        var link: AgentLink? = null
        try {
            link = welcome(session, channel)
            if (link != null) read(session, channel, link)
        } catch (e: CancellationException) {
            link?.onAborted(e)
            throw e
        } catch (e: Exception) {
            link?.onAborted(e)
        } finally {
            outbound.close()
            writer.join()
        }
        link?.let { end(session, it) }
    }

    private suspend fun welcome(session: DefaultWebSocketSession, channel: KtorAgentChannel): AgentLink? {
        val first = withTimeoutOrNull(HANDSHAKE_TIMEOUT) { text(session) }
        val decoded = first?.let(ProtocolCodec::decode) ?: Decoded.Malformed("no hello within $HANDSHAKE_TIMEOUT", null)
        return when (val outcome = handshake.answer(decoded)) {
            is AgentHandshake.Outcome.Refused -> {
                channel.send(ProtocolCodec.encode(outcome.reply))
                channel.close(outcome.closeCode, outcome.reply.message)
                expectation.link.completeExceptionally(AgentRefusedException(outcome.reply.message))
                null
            }
            is AgentHandshake.Outcome.Accepted -> {
                channel.send(ProtocolCodec.encode(outcome.reply))
                val link = AgentLink(outcome.hello, channel)
                if (expectation.link.complete(link)) {
                    link
                } else {
                    channel.close(CloseCodes.NORMAL, "launch cancelled")
                    null
                }
            }
        }
    }

    private suspend fun text(session: DefaultWebSocketSession): String? {
        val frame = session.incoming.receiveCatching().getOrNull() ?: return null
        return (frame as? Frame.Text)?.readText()
    }

    private suspend fun read(session: DefaultWebSocketSession, channel: KtorAgentChannel, link: AgentLink) {
        for (frame in session.incoming) {
            when (frame) {
                is Frame.Text -> link.receive(frame.readText())
                is Frame.Binary -> channel.close(CloseCodes.UNSUPPORTED, "text frames only")
                else -> Unit
            }
        }
    }

    private suspend fun end(session: DefaultWebSocketSession, link: AgentLink) {
        val reason = runCatching { session.closeReason.await() }.getOrNull()
        when (reason?.code) {
            CloseReason.Codes.NORMAL.code, CloseReason.Codes.GOING_AWAY.code -> link.onClosed(reason.code.toInt(), reason.message)
            else -> link.onAborted(IllegalStateException(reason?.let { "closed with code ${it.code}: ${it.message}" } ?: "connection lost"))
        }
    }

    private companion object {
        val HANDSHAKE_TIMEOUT = 10.seconds
    }
}
