package dev.blockwright.agent.control

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.net.URI
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class JdkControlTransportTest {
    private val server = RawWebSocketServer()
    private val events = LinkedBlockingQueue<String>()
    private val handler = object : ControlHandler {
        override fun onOpen() { events.add("open") }
        override fun onFrame(text: String) { events.add("frame:${text.length}") }
        override fun onTooLarge() { events.add("too-large") }
        override fun onBinary() { events.add("binary") }
        override fun onClosed(code: Int, reason: String) { events.add("closed:$code") }
        override fun onFailure(cause: Throwable) { events.add("failure") }
    }

    @AfterEach
    fun stop() {
        server.close()
    }

    private fun connect(token: String = "secret-token"): JdkControlTransport =
        JdkControlTransport(URI("ws://127.0.0.1:${server.port}/agent"), token).also { it.connect(handler) }

    private fun next(): String? = events.poll(10, TimeUnit.SECONDS)

    @Test
    fun `sends the token as a bearer header and nothing in the url`(): Unit {
        connect()
        assertEquals("open", next())
        assertEquals("Bearer secret-token", server.headers.poll(10, TimeUnit.SECONDS)?.get("authorization"))
    }

    @Test
    fun `delivers text sent by the peer and sends text back`(): Unit {
        val transport = connect()
        assertEquals("open", next())
        transport.send("{\"type\":\"hello\"}")
        assertEquals("{\"type\":\"hello\"}", server.received())
        server.sendText("x".repeat(100))
        assertEquals("frame:100", next())
    }

    @Test
    fun `reassembles a fragmented frame`(): Unit {
        connect()
        assertEquals("open", next())
        server.sendText("y".repeat(5000), fragments = 4)
        assertEquals("frame:5000", next())
    }

    @Test
    fun `drops a frame beyond the cap and keeps reading afterwards`(): Unit {
        connect()
        assertEquals("open", next())
        server.sendText("z".repeat(70_000))
        assertEquals("too-large", next())
        server.sendText("ok")
        assertEquals("frame:2", next())
    }

    @Test
    fun `reports a binary frame`(): Unit {
        connect()
        assertEquals("open", next())
        server.sendBinary()
        assertEquals("binary", next())
        server.sendText("ok")
        assertEquals("frame:2", next())
    }

    @Test
    fun `reports a close frame with its code`(): Unit {
        connect()
        assertEquals("open", next())
        server.sendClose()
        assertEquals("closed:1001", next())
    }

    @Test
    fun `reports a refused connection as a failure before any open`(): Unit {
        val port = server.port
        server.close()
        JdkControlTransport(URI("ws://127.0.0.1:$port/agent"), "t").connect(handler)
        assertEquals("failure", next())
        assertNull(events.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `closeAndFlush delivers what was queued in order and then the close frame`(): Unit {
        val transport = connect()
        assertEquals("open", next())
        transport.send("first")
        transport.send("second")
        transport.closeAndFlush(1000, "client stopping", 5_000)
        assertEquals("first", server.received())
        assertEquals("second", server.received())
        assertEquals(1000, server.closeCode())
    }

    @Test
    fun `sends from several threads arrive whole and each once`(): Unit {
        val transport = connect()
        assertEquals("open", next())
        val threads = (1..4).map { t -> Thread { repeat(25) { transport.send("t$t-$it") } } }
        threads.forEach(Thread::start)
        threads.forEach(Thread::join)
        transport.closeAndFlush(1000, "done", 5_000)
        val got = generateSequence { server.received()?.takeIf { it.isNotEmpty() } }.take(100).toList()
        assertEquals((1..4).flatMap { t -> (0 until 25).map { "t$t-$it" } }.toSet(), got.toSet())
        assertEquals(100, got.size)
    }

    @Test
    fun `closeAndFlush before the socket opened does nothing`(): Unit {
        JdkControlTransport(URI("ws://127.0.0.1:${server.port}/agent"), "t").closeAndFlush(1000, "x", 100)
        assertNull(server.headers.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `send before the socket opens is ignored`(): Unit {
        val transport = JdkControlTransport(URI("ws://127.0.0.1:${server.port}/agent"), "t")
        transport.send("lost")
        transport.close(1000, "none")
        assertNull(server.headers.poll(300, TimeUnit.MILLISECONDS))
    }
}
