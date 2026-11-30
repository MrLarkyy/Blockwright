package dev.blockwright.agent.control

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ControlSetupTest {
    private val shutdowns = mutableListOf<String>()
    private val reports = mutableListOf<String>()

    private fun create(url: String?, token: String?) =
        ControlSetup.create(url, token, "logic", lazy { FakeGame() }, { shutdowns += it }, { reports += it })

    @Test
    fun `no url means no control and no stop`(): Unit {
        assertNull(create(null, "t"))
        assertNull(create(" ", "t"))
        assertTrue(shutdowns.isEmpty())
        assertTrue(reports.isEmpty())
    }

    @Test
    fun `an url that cannot be trusted or a missing token is refused and stops the client`(): Unit {
        listOf(
            "wss://127.0.0.1:4711/agent" to "t",
            "http://127.0.0.1:4711/agent" to "t",
            "ws://192.168.1.2:4711/agent" to "t",
            "ws://example.com:4711/agent" to "t",
            "ws://user:pw@127.0.0.1:4711/agent" to "t",
            "ws://127.0.0.1/agent" to "t",
            "not a url" to "t",
            "ws://127.0.0.1:4711/agent" to null,
            "ws://127.0.0.1:4711/agent" to "",
        ).forEach { (url, token) ->
            shutdowns.clear()
            assertNull(create(url, token), "$url / $token")
            assertEquals(listOf("control-refused"), shutdowns, "$url / $token")
        }
        assertEquals(9, reports.size)
    }

    @Test
    fun `a loopback ws url parses`(): Unit {
        assertNotNull(ControlSetup.parse("ws://127.0.0.1:4711/agent"))
        assertNotNull(ControlSetup.parse("ws://[::1]:4711/agent"))
    }
}
