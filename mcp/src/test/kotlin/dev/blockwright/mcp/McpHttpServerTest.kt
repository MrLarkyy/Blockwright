package dev.blockwright.mcp

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class McpHttpServerTest {
    private val token = McpToken.of("m".repeat(40))
    private val api = ApiClient(URI("http://127.0.0.1:1"), "unused")
    private val server = McpHttpServer(BlockwrightMcpServer(api, RealOpenApi.operations).build(), token)
    private val http = HttpClient.newHttpClient()

    @AfterEach
    fun stop() {
        server.close()
        api.close()
        http.shutdownNow()
    }

    private val initialize = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}"""

    private fun post(body: String = initialize, bearer: String? = token.reveal(), origin: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI(server.url))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .also { builder ->
                bearer?.let { builder.header("Authorization", "Bearer $it") }
                origin?.let { builder.header("Origin", it) }
            }
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun noTokenIs401WithAChallenge() {
        val response = post(bearer = null)
        assertEquals(401, response.statusCode())
        assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElse(null))
    }

    @Test
    fun aWrongTokenIs401() {
        assertEquals(401, post(bearer = "x".repeat(40)).statusCode())
        assertEquals(401, post(bearer = "").statusCode())
    }

    @Test
    fun theRightTokenInitializesASession() {
        val response = post()
        assertEquals(200, response.statusCode(), response.body())
        assertTrue(response.headers().firstValue("Mcp-Session-Id").isPresent)
        assertTrue("blockwright" in response.body())
    }

    @Test
    fun aForeignOriginIs403EvenWithTheToken() {
        for (origin in listOf("http://evil.example", "https://attacker.test:8443", "null")) {
            assertEquals(403, post(origin = origin).statusCode(), origin)
        }
    }

    @Test
    fun aLoopbackOriginIsAccepted() {
        assertEquals(200, post(origin = "http://localhost:3000").statusCode())
    }

    @Test
    fun aBodyOver64KiBIs413() {
        val padding = "a".repeat(McpHttpServer.MAX_BODY_BYTES.toInt() + 1)
        assertEquals(413, post(body = """{"jsonrpc":"2.0","id":1,"method":"ping","params":{"pad":"$padding"}}""").statusCode())
    }

    @Test
    fun itListensOnLoopbackOnly() {
        assertEquals("127.0.0.1", server.host)
        assertTrue(server.url.startsWith("http://127.0.0.1:"))
        assertThrows(IllegalArgumentException::class.java) { McpHttpServer(BlockwrightMcpServer(api, emptyList()).build(), token, host = "0.0.0.0") }
        assertThrows(IllegalArgumentException::class.java) { McpHttpServer(BlockwrightMcpServer(api, emptyList()).build(), token, host = "192.168.1.5") }
    }

    @Test
    fun theTokenNeverShowsInItsDescription() {
        assertFalse(token.reveal() in token.toString())
        assertFalse(token.reveal() in server.token.toString())
        assertFalse(token.reveal() in api.toString())
    }

    @Test
    fun aGeneratedTokenIsLongEnoughAndUnique() {
        val first = McpToken.generate()
        assertTrue(first.reveal().length >= McpToken.MIN_LENGTH)
        assertFalse(first.matches(McpToken.generate().reveal()))
        assertThrows(IllegalArgumentException::class.java) { McpToken.of("short") }
        assertThrows(IllegalArgumentException::class.java) { McpToken.of("bad token ".repeat(5)) }
    }

    @Test
    fun closingIsIdempotentAndStopsListening() {
        server.close()
        server.close()
        assertThrows(ConnectException::class.java) { post() }
    }
}
