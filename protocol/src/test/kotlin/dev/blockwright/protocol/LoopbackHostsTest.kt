package dev.blockwright.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.net.URI

class LoopbackHostsTest {
    @Test
    fun `accepts a ws url on this machine with a port`(): Unit {
        listOf("ws://127.0.0.1:4711/agent", "ws://localhost:1/agent", "ws://[::1]:65535/agent")
            .forEach { assertEquals(true, LoopbackHosts.isControlUrl(URI(it)), it) }
    }

    @Test
    fun `refuses other hosts, schemes, missing ports and credentials`(): Unit {
        listOf(
            "ws://0.0.0.0:4711/a", "ws://192.168.1.2:4711/a", "ws://example.com:4711/a", "ws://127.0.0.1.evil.test:4711/a",
            "wss://127.0.0.1:4711/a", "http://127.0.0.1:4711/a", "ws://127.0.0.1/a", "ws://user@127.0.0.1:4711/a", "ws://127.0.0.1:70000/a",
        ).forEach { assertEquals(false, LoopbackHosts.isControlUrl(URI(it)), it) }
    }
}
