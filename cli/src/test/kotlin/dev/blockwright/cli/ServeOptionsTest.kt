package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiToken
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

class ServeOptionsTest {
    private val token = "api-token-0123456789abcdef0123456789"

    private fun parse(vararg args: String, env: Map<String, String> = emptyMap()) = ServeOptions.parse(args.toList(), env)

    @Test
    fun defaultsToAnyFreePortAndAGeneratedToken() {
        val options = parse()

        assertEquals(0, options.port)
        assertNull(options.agentJar)
        assertNull(options.token)
    }

    @Test
    fun readsThePortAndTheAgentJar() {
        val options = parse("--port", "8123", "--agent-jar", "a.jar")

        assertEquals(8123, options.port)
        assertEquals(Path.of("a.jar"), options.agentJar)
    }

    @Test
    fun thePortIsBoundedAndNeedsAValue() {
        listOf(listOf("--port", "-1"), listOf("--port", "65536"), listOf("--port", "x"), listOf("--port")).forEach {
            assertThrows(UsageException::class.java) { ServeOptions.parse(it, emptyMap()) }
        }
        assertEquals(65535, parse("--port", "65535").port)
    }

    @Test
    fun anUnknownOptionIsAUsageError() {
        assertThrows(UsageException::class.java) { parse("--host", "0.0.0.0") }
        assertThrows(UsageException::class.java) { parse("extra") }
    }

    @Test
    fun theTokenComesFromTheEnvironment() {
        assertNotNull(parse(env = mapOf(McpOptions.API_TOKEN_ENV to token)).token)
        assertNull(parse(env = mapOf(McpOptions.API_TOKEN_ENV to "  ")).token)
    }

    @Test
    fun anUnusableTokenIsAUsageErrorThatDoesNotEchoIt() {
        val bad = "short token!"

        val e = assertThrows(UsageException::class.java) { parse(env = mapOf(McpOptions.API_TOKEN_ENV to bad)) }

        assertFalse(bad in e.message.orEmpty())
        assertTrue(McpOptions.API_TOKEN_ENV in e.message.orEmpty())
    }

    @Test
    fun theOptionsTextHidesTheToken() {
        val options = ServeOptions(token = ApiToken.of(token))

        assertFalse(token in options.toString())
    }
}
