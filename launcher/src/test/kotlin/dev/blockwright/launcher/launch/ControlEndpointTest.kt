package dev.blockwright.launcher.launch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.URI

class ControlEndpointTest {
    private val token = "0123456789abcdef0123456789abcdef"

    private fun endpoint(url: String, token: String = this.token) = ControlEndpoint(URI(url), token)

    @Test
    fun acceptsLoopbackWebSocketUrls() {
        listOf("ws://127.0.0.1:4711/agent", "ws://localhost:1/agent", "ws://[::1]:65535/agent").forEach { endpoint(it) }
    }

    @Test
    fun refusesEveryOtherHost() {
        listOf("ws://0.0.0.0:4711/agent", "ws://192.168.1.2:4711/agent", "ws://example.com:4711/agent", "ws://127.0.0.1.evil.test:4711/agent")
            .forEach { assertThrows<IllegalArgumentException>(it) { endpoint(it) } }
    }

    @Test
    fun refusesOtherSchemesMissingPortsAndCredentials() {
        listOf("wss://127.0.0.1:4711/agent", "http://127.0.0.1:4711/agent", "ws://127.0.0.1/agent", "ws://user@127.0.0.1:4711/agent", "ws://127.0.0.1:4711/agent?x=1", "ws://127.0.0.1:4711/agent#f")
            .forEach { assertThrows<IllegalArgumentException>(it) { endpoint(it) } }
    }

    @Test
    fun theTokenIs32LowerCaseHexCharacters() {
        listOf("", "short", token.uppercase(), token + "0", "g".repeat(32)).forEach {
            assertThrows<IllegalArgumentException>(it) { endpoint("ws://127.0.0.1:4711/agent", it) }
        }
    }

    @Test
    fun generatedTokensAreValidAndDifferent() {
        val first = ControlEndpoint.newToken()
        assertTrue(Regex("[0-9a-f]{32}").matches(first))
        assertNotEquals(first, ControlEndpoint.newToken())
    }

    @Test
    fun toStringHidesTheToken() {
        val text = endpoint("ws://127.0.0.1:4711/agent").toString()
        assertFalse(token in text)
        assertEquals("ControlEndpoint(ws://127.0.0.1:4711/agent)", text)
    }
}
