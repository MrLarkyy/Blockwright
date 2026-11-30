package dev.blockwright.orchestrator.control

import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Welcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentHandshakeTest {
    private val hello = Hello(0, "1.0", "26.3", "logic")

    @Test
    fun `a hello of the supported version is welcomed with that version`(): Unit {
        val outcome = AgentHandshake(0).answer(Decoded.Message(hello))
        assertEquals(AgentHandshake.Outcome.Accepted(hello, Welcome(0)), outcome)
    }

    @Test
    fun `another version is refused naming both and closing 4001`(): Unit {
        val outcome = AgentHandshake(1).answer(Decoded.Message(hello)) as AgentHandshake.Outcome.Refused
        assertEquals(ErrorMessage(ErrorCode.VERSION_MISMATCH, "agent speaks protocol 0, orchestrator 1"), outcome.reply)
        assertEquals(4001, outcome.closeCode)
    }

    @Test
    fun `anything but a hello first is refused with handshake_required and 4000`(): Unit {
        listOf(
            Decoded.Message(GetPlayerState(1)),
            Decoded.Message(Welcome(0)),
            Decoded.Unknown("fly", 3),
            Decoded.Malformed("not json", null),
            Decoded.Invalid("bad", null),
        ).forEach { first ->
            val outcome = AgentHandshake(0).answer(first) as AgentHandshake.Outcome.Refused
            assertEquals(ErrorCode.HANDSHAKE_REQUIRED, outcome.reply.code, first.toString())
            assertEquals(4000, outcome.closeCode)
            assertTrue(outcome.reply.id == null)
        }
    }
}
