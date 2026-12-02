package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class McpOptionsTest {
    private val apiToken = "api-token-0123456789abcdef0123456789"
    private val mcpToken = "mcp-token-0123456789abcdef0123456789"

    private fun parse(vararg args: String, env: Map<String, String> = emptyMap()) = McpOptions.parse(args.toList(), env)

    private fun usageError(vararg args: String, env: Map<String, String> = emptyMap()): String =
        assertThrows(UsageException::class.java) { parse(*args, env = env) }.message.orEmpty()

    @Test
    fun noFlagsMeansStdioAgainstTheLocalApi() {
        val options = parse()
        assertFalse(options.http)
        assertNull(options.apiUrl)
        assertNull(options.mcpToken)
    }

    @Test
    fun httpTakesAPort() {
        val options = parse("--http", "--port", "8123")
        assertTrue(options.http)
        assertEquals(8123, options.port)
    }

    @Test
    fun anUnknownFlagIsAUsageError() {
        assertTrue("--bogus" in usageError("--bogus"))
    }

    @Test
    fun aMissingOrBadValueIsAUsageError() {
        usageError("--http", "--port")
        usageError("--http", "--port", "70000")
        usageError("--http", "--port", "x")
        usageError("--agent-jar")
        usageError("--port", "80")
    }

    @Test
    fun apiUrlNeedsTheTokenFromTheEnvironment() {
        assertTrue(McpOptions.API_TOKEN_ENV in usageError("--api-url", "http://127.0.0.1:9"))
        val options = parse("--api-url", "http://127.0.0.1:9", env = mapOf(McpOptions.API_TOKEN_ENV to apiToken))
        assertEquals(apiToken, options.apiToken)
    }

    @Test
    fun aTokenIsNeverSentInClearTextToAnotherHost() {
        val env = mapOf(McpOptions.API_TOKEN_ENV to apiToken)
        usageError("--api-url", "http://example.com", env = env)
        assertNotNull(parse("--api-url", "https://example.com", env = env).apiUrl)
        usageError("--api-url", "not a url", env = env)
    }

    @Test
    fun aBadMcpTokenIsRefusedWithoutEchoingIt() {
        val message = usageError(env = mapOf(McpOptions.MCP_TOKEN_ENV to "short!"))
        assertFalse("short!" in message)
        assertNotNull(parse(env = mapOf(McpOptions.MCP_TOKEN_ENV to mcpToken)).mcpToken)
    }

    @Test
    fun secretsNeverShowInTheOptionsText() {
        val options = parse("--api-url", "http://127.0.0.1:9", env = mapOf(McpOptions.API_TOKEN_ENV to apiToken, McpOptions.MCP_TOKEN_ENV to mcpToken))
        assertFalse(apiToken in options.toString() || mcpToken in options.toString())
    }

    @Test
    fun theCliMapsUsageErrorsToExitCodeTwo() {
        val err = ByteArrayOutputStream()
        val cli = BlockwrightCli(emptyMap(), java.io.InputStream.nullInputStream(), ByteArrayOutputStream(), PrintStream(err))
        assertEquals(BlockwrightCli.EXIT_USAGE, cli.run(listOf("mcp", "--bogus")))
        assertEquals(BlockwrightCli.EXIT_USAGE, cli.run(listOf("mcp", "--api-url", "http://127.0.0.1:9")))
        assertEquals(BlockwrightCli.EXIT_USAGE, cli.run(listOf("bogus")))
        assertEquals(BlockwrightCli.EXIT_USAGE, cli.run(emptyList()))
        assertTrue(err.toString().contains("usage:"))
    }
}
