package dev.blockwright.orchestrator.control

import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Welcome

/** Decides on the first frame of a connection: a [Hello] of the supported protocol version is welcomed, anything else refused. */
class AgentHandshake(private val supportedVersion: Int) {
    sealed interface Outcome {
        val reply: ControlMessage

        data class Accepted(val hello: Hello, override val reply: Welcome) : Outcome

        data class Refused(override val reply: ErrorMessage, val closeCode: Int) : Outcome
    }

    fun answer(first: Decoded): Outcome {
        val hello = (first as? Decoded.Message)?.message as? Hello
            ?: return Outcome.Refused(ErrorMessage(ErrorCode.HANDSHAKE_REQUIRED, "the first message must be hello"), CloseCodes.HANDSHAKE_REQUIRED)
        ProtocolVersion.check(hello.version, supportedVersion)?.let {
            return Outcome.Refused(ErrorMessage(ErrorCode.VERSION_MISMATCH, it), CloseCodes.VERSION_MISMATCH)
        }
        return Outcome.Accepted(hello, Welcome(supportedVersion))
    }
}
