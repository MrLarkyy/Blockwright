package dev.blockwright.agent.control

import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Welcome

/**
 * The agent's side of one control connection: says hello when the socket opens, waits for the welcome, then hands
 * requests to the [dispatcher]. A refused handshake or a lost channel asks [shutdown] to stop the client, because a
 * client nobody can steer must not keep running; [report] gets the refusal text.
 */
class ControlSession(
    private val transport: ControlTransport,
    private val hello: Hello,
    private val dispatcher: ControlDispatcher,
    private val shutdown: (String) -> Unit,
    private val report: (String) -> Unit = {},
) : ControlHandler {
    private enum class State { CONNECTING, AWAITING_WELCOME, READY, CLOSED }

    @Volatile private var state = State.CONNECTING
    @Volatile private var opened = false

    val isReady: Boolean get() = state == State.READY

    fun send(message: ControlMessage) {
        if (state != State.READY) return
        val text = ProtocolCodec.encode(message)
        if (text.toByteArray(Charsets.UTF_8).size <= ProtocolCodec.MAX_FRAME_BYTES) {
            transport.send(text)
            return
        }
        // Events carry capped texts; an oversized reply is answered with an error the orchestrator can match by id.
        val id = (message as? AgentReply)?.id ?: return
        transport.send(ProtocolCodec.encode(ErrorMessage(ErrorCode.TOO_LARGE, "reply exceeds ${ProtocolCodec.MAX_FRAME_BYTES} bytes", id)))
    }

    fun sendEvent(event: AgentEvent) = send(event)

    override fun onOpen() {
        opened = true
        state = State.AWAITING_WELCOME
        transport.send(ProtocolCodec.encode(hello))
    }

    override fun onFrame(text: String) {
        val decoded = ProtocolCodec.decode(text)
        when (state) {
            State.AWAITING_WELCOME -> handshake(decoded)
            State.READY -> serve(decoded)
            State.CONNECTING, State.CLOSED -> Unit
        }
    }

    override fun onTooLarge() {
        if (state == State.CLOSED) return
        transport.send(ProtocolCodec.encode(ErrorMessage(ErrorCode.TOO_LARGE, "frame exceeds ${ProtocolCodec.MAX_FRAME_BYTES} bytes")))
        transport.close(CloseCodes.TOO_BIG, "frame too large")
        lose()
    }

    override fun onBinary() {
        if (state == State.CLOSED) return
        transport.close(CloseCodes.UNSUPPORTED, "text frames only")
        lose()
    }

    override fun onClosed(code: Int, reason: String) = lose()

    override fun onFailure(cause: Throwable) = lose()

    private fun lose() {
        val wasOpened = opened
        state = State.CLOSED
        shutdown(if (wasOpened) "control-closed" else "control-unreachable")
    }

    private fun handshake(decoded: Decoded) {
        val welcome = (decoded as? Decoded.Message)?.message
        when (welcome) {
            is Welcome -> ProtocolVersion.check(welcome.version)?.let { return refuse(it) }
            is ErrorMessage -> return refuse(welcome.message)
            else -> return refuse("the orchestrator did not answer the hello with a welcome")
        }
        state = State.READY
    }

    private fun refuse(text: String) {
        state = State.CLOSED
        report(text)
        transport.close(CloseCodes.NORMAL, "refused")
        shutdown("control-refused")
    }

    private fun serve(decoded: Decoded) {
        when (decoded) {
            is Decoded.Message -> when (val message = decoded.message) {
                is AgentRequest -> dispatcher.submit(message)
                else -> error(ErrorCode.INVALID_MESSAGE, "the agent does not accept ${message::class.simpleName}", null)
            }
            is Decoded.Unknown -> error(ErrorCode.UNKNOWN_MESSAGE, "unknown message type '${decoded.type}'", decoded.id)
            is Decoded.Malformed -> error(ErrorCode.MALFORMED, decoded.reason, decoded.id)
            is Decoded.Invalid -> error(ErrorCode.INVALID_MESSAGE, decoded.reason, decoded.id)
        }
    }

    private fun error(code: ErrorCode, message: String, id: Long?) = send(ErrorMessage(code, message, id))
}
