package dev.blockwright.orchestrator.control

import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Hello
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * One welcomed agent: requests go out through [channel] and are answered by the reply (or error) carrying the same
 * id; events go to the listeners. The transport calls [receive], [onClosed] and [onAborted]; [closed] tells a clean
 * stop (close frame) from a lost connection.
 */
class AgentLink(val hello: Hello, private val channel: AgentChannel) {
    private val pending = ConcurrentHashMap<Long, CompletableFuture<ControlMessage>>()
    private val listeners = CopyOnWriteArrayList<(AgentEvent) -> Unit>()

    val closed = CompletableFuture<LinkClosed>()

    /**
     * Completes with the reply, or with the `error` message the agent answered with; fails with a
     * [java.util.concurrent.TimeoutException] after [timeout] or when the connection ends first.
     */
    fun request(message: AgentRequest, timeout: Duration): CompletableFuture<ControlMessage> =
        requestRaw(message.id, ProtocolCodec.encode(message), timeout)

    /** Sends a frame as it is and waits for the answer to [id]; for tests of the agent's handling of invalid frames. */
    internal fun requestRaw(id: Long, frame: String, timeout: Duration): CompletableFuture<ControlMessage> {
        val answer = CompletableFuture<ControlMessage>()
        if (pending.putIfAbsent(id, answer) != null) {
            answer.completeExceptionally(IllegalStateException("request id $id is already waiting for an answer"))
            return answer
        }
        answer.whenComplete { _, _ -> pending.remove(id, answer) }
        answer.orTimeout(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        if (closed.isDone) answer.completeExceptionally(IllegalStateException("the agent connection is closed")) else channel.send(frame)
        return answer
    }

    fun onEvent(listener: (AgentEvent) -> Unit) {
        listeners += listener
    }

    /** Ends the connection with a close frame; the agent's client then stops by itself. */
    fun close() {
        channel.close(CloseCodes.NORMAL, "orchestrator closing")
        onClosed(CloseCodes.NORMAL, "orchestrator closing")
    }

    fun receive(text: String) {
        when (val decoded = ProtocolCodec.decode(text)) {
            is Decoded.Message -> accept(decoded.message)
            is Decoded.Unknown -> reject(ErrorCode.UNKNOWN_MESSAGE, "unknown message type '${decoded.type}'", decoded.id)
            is Decoded.Malformed -> reject(ErrorCode.MALFORMED, decoded.reason, decoded.id)
            is Decoded.Invalid -> reject(ErrorCode.INVALID_MESSAGE, decoded.reason, decoded.id)
        }
    }

    fun onClosed(code: Int, reason: String) = end(LinkClosed.Clean(code, reason))

    fun onAborted(cause: Throwable?) = end(LinkClosed.Aborted(cause))

    private fun accept(message: ControlMessage) {
        when (message) {
            is AgentReply -> pending[message.id]?.complete(message)
            is ErrorMessage -> message.id?.let { pending[it]?.complete(message) }
            is AgentEvent -> listeners.forEach { it(message) }
            else -> reject(ErrorCode.INVALID_MESSAGE, "the orchestrator does not accept ${message::class.simpleName}", null)
        }
    }

    private fun reject(code: ErrorCode, text: String, id: Long?) = channel.send(ProtocolCodec.encode(ErrorMessage(code, text, id)))

    private fun end(how: LinkClosed) {
        if (!closed.complete(how)) return
        pending.values.forEach { it.completeExceptionally(IllegalStateException("the agent connection ended before the answer")) }
    }
}
