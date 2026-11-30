package dev.blockwright.agent.control

import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.Welcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ControlSessionTest {
    private class RecordingTransport : ControlTransport {
        val sent = mutableListOf<String>()
        val closes = mutableListOf<Int>()
        override fun send(text: String) { sent += text }
        override fun close(code: Int, reason: String) { closes += code }
        fun messages(): List<ControlMessage> = sent.map { (ProtocolCodec.decode(it) as Decoded.Message).message }
    }

    private val hello = Hello(ProtocolVersion.CURRENT, "1.0", "26.3", "logic")
    private val transport = RecordingTransport()
    private val game = FakeGame()
    private val shutdowns = mutableListOf<String>()
    private val reports = mutableListOf<String>()
    private val dispatcher = ControlDispatcher(lazy { game }, { /* replies are checked in the dispatcher test */ })
    private val session = ControlSession(transport, hello, dispatcher, { shutdowns += it }, { reports += it })

    private fun ready() {
        session.onOpen()
        session.onFrame(ProtocolCodec.encode(Welcome(ProtocolVersion.CURRENT)))
    }

    @Test
    fun `says hello when the socket opens and holds events until the welcome`(): Unit {
        session.onOpen()
        session.sendEvent(Joined("Bot"))
        assertEquals(listOf<ControlMessage>(hello), transport.messages())
        assertFalse(session.isReady)
    }

    @Test
    fun `a welcome opens the session and events then go out`(): Unit {
        ready()
        session.sendEvent(Joined("Bot"))
        assertTrue(session.isReady)
        assertEquals(listOf(hello, Joined("Bot")), transport.messages())
        assertTrue(shutdowns.isEmpty())
    }

    @Test
    fun `a disconnect before any join carries its translation key`(): Unit {
        ready()
        session.sendEvent(Disconnected("no auth", "disconnect.loginFailedInfo"))
        assertEquals(listOf(hello, Disconnected("no auth", "disconnect.loginFailedInfo")), transport.messages())
    }

    @Test
    fun `an error instead of a welcome is reported and stops the client`(): Unit {
        session.onOpen()
        session.onFrame(ProtocolCodec.encode(ErrorMessage(ErrorCode.VERSION_MISMATCH, "agent speaks protocol 1, orchestrator 2")))
        assertEquals(listOf("agent speaks protocol 1, orchestrator 2"), reports)
        assertEquals(listOf("control-refused"), shutdowns)
        assertEquals(listOf(1000), transport.closes)
    }

    @Test
    fun `a welcome of another protocol version is refused`(): Unit {
        session.onOpen()
        session.onFrame(ProtocolCodec.encode(Welcome(7)))
        assertEquals(listOf("control-refused"), shutdowns)
        assertEquals(1, reports.size)
    }

    @Test
    fun `a request goes to the dispatcher and an unexpected message gets an error`(): Unit {
        ready()
        session.onFrame(ProtocolCodec.encode(GetCurrentScreen(5)))
        dispatcher.drain()
        assertEquals(listOf("screen"), game.calls)
        session.onFrame(ProtocolCodec.encode(Welcome(ProtocolVersion.CURRENT)))
        assertEquals(ErrorCode.INVALID_MESSAGE, (transport.messages().last() as ErrorMessage).code)
    }

    @Test
    fun `unknown and malformed frames are answered with the id when there is one`(): Unit {
        ready()
        session.onFrame("""{"type":"teleport","id":9}""")
        session.onFrame("not json")
        val errors = transport.messages().filterIsInstance<ErrorMessage>()
        assertEquals(listOf(ErrorCode.UNKNOWN_MESSAGE, ErrorCode.MALFORMED), errors.map { it.code })
        assertEquals(9L, errors.first().id)
    }

    @Test
    fun `an oversized frame is answered, the socket closed with 1009 and the client stopped`(): Unit {
        ready()
        session.onTooLarge()
        assertEquals(ErrorCode.TOO_LARGE, (transport.messages().last() as ErrorMessage).code)
        assertEquals(listOf(1009), transport.closes)
        assertEquals(listOf("control-closed"), shutdowns)
    }

    @Test
    fun `an oversized reply becomes too_large with its id and the session stays open`(): Unit {
        ready()
        game.entities = (1..256).map { EntityInfo(it, "minecraft:cow", "u-$it", "n".repeat(1000), 0.0, 0.0, 0.0) }
        val sending = ControlDispatcher(lazy { game }, { session.send(it) })
        sending.submit(GetVisibleEntities(7))
        sending.drain()
        val error = transport.messages().last() as ErrorMessage
        assertEquals(ErrorMessage(ErrorCode.TOO_LARGE, "reply exceeds 65536 bytes", 7), error)
        assertTrue(transport.sent.all { it.toByteArray().size <= ProtocolCodec.MAX_FRAME_BYTES })
        assertTrue(transport.closes.isEmpty())
        assertTrue(session.isReady)
        assertTrue(shutdowns.isEmpty())
        session.sendEvent(Joined("Bot"))
        assertEquals(Joined("Bot"), transport.messages().last())
    }

    @Test
    fun `an oversized event is dropped instead of breaking the frame cap`(): Unit {
        ready()
        val before = transport.sent.size
        session.sendEvent(Joined("x".repeat(70_000)))
        assertEquals(before, transport.sent.size)
    }

    @Test
    fun `a binary frame closes with 1003`(): Unit {
        ready()
        session.onBinary()
        assertEquals(listOf(1003), transport.closes)
        assertEquals(listOf("control-closed"), shutdowns)
    }

    @Test
    fun `a closed channel after the handshake asks for control-closed once the session sends nothing more`(): Unit {
        ready()
        session.onClosed(1006, "gone")
        session.sendEvent(Joined("Bot"))
        assertEquals(listOf("control-closed"), shutdowns)
        assertEquals(1, transport.sent.size)
    }

    @Test
    fun `a failure before the socket opened is control-unreachable`(): Unit {
        session.onFailure(RuntimeException("connection refused"))
        assertEquals(listOf("control-unreachable"), shutdowns)
    }
}
