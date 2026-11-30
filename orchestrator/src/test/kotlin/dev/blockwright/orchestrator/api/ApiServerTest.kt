package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.net.http.WebSocketHandshakeException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class ApiServerTest {
    private val http = HttpClient.newHttpClient()

    private fun send(server: ApiServer, method: String, path: String, token: String?, body: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}$path"))
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .also { builder -> token?.let { builder.header("Authorization", "Bearer $it") } }
            .also { builder -> body?.let { builder.header("Content-Type", "application/json") } }
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun aRealPortAnswers401WithoutTheTokenAndServesWithIt() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { server ->
            assertEquals("127.0.0.1", server.host)
            assertTrue(server.port > 0)
            assertEquals(401, send(server, "GET", "/v0/sessions", null).statusCode())
            assertEquals(401, send(server, "GET", "/v0/sessions", "x".repeat(40)).statusCode())
            val ok = send(server, "GET", "/v0/sessions", server.token.reveal())
            assertEquals(200, ok.statusCode())
            assertEquals("[]", ok.body())
            assertEquals(200, send(server, "GET", "/v0/openapi.json", server.token.reveal()).statusCode())
        }
    }

    @Test
    fun aWebSocketUpgradeWithoutTheTokenIsRefusedWith401AndWithItIsAccepted() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { server ->
            val uri = URI("ws://127.0.0.1:${server.port}/v0/events")
            val listener = object : WebSocket.Listener {}
            val refused = assertThrows(ExecutionException::class.java) { http.newWebSocketBuilder().buildAsync(uri, listener).get(WAIT_SECONDS, TimeUnit.SECONDS) }
            assertEquals(401, (refused.cause as WebSocketHandshakeException).response.statusCode())
            val socket = http.newWebSocketBuilder().header("Authorization", "Bearer ${server.token.reveal()}").buildAsync(uri, listener).get(WAIT_SECONDS, TimeUnit.SECONDS)
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(WAIT_SECONDS, TimeUnit.SECONDS)
        }
    }

    @Test
    fun aChunkedBodyOverTheLimitIs413WithoutBeingReadWhole() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { server ->
            val big = """{"server":{"host":"${"a".repeat(ApiConfig.DEFAULT_MAX_BODY_BYTES * 4)}","port":1}}""".toByteArray()
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}/v0/sessions"))
                .header("Authorization", "Bearer ${server.token.reveal()}")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream { big.inputStream() })
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            assertEquals(413, response.statusCode())
            assertTrue("payload_too_large" in response.body())
        }
    }

    @Test
    fun itListensOnLoopbackOnly() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { server ->
            val outside = NetworkInterface.networkInterfaces().toList().flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress && it.address.size == IPV4 }
            assumeTrue(outside != null, "this machine has no non-loopback IPv4 address")
            assertThrows(IOException::class.java) {
                Socket().use { it.connect(InetSocketAddress(outside, server.port), CONNECT_MILLIS) }
            }
        }
    }

    @Test
    fun closeStopsEveryClientAndTheControlEndpoint() {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val controlPort = endpoint.port
        var closed = false
        val server = ApiServer(ApiConfig(), spawner, endpoint, onClose = { closed = true })
        val created = send(server, "POST", "/v0/sessions", server.token.reveal(), """{"server":{"host":"127.0.0.1","port":25565}}""")
        assertEquals(201, created.statusCode())
        val client = spawner.next()
        val port = server.port

        server.close()

        assertEquals(1, client.stops.get())
        assertTrue(closed)
        assertThrows(IOException::class.java) { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), CONNECT_MILLIS) } }
        assertThrows(IOException::class.java) { Socket().use { it.connect(InetSocketAddress("127.0.0.1", controlPort), CONNECT_MILLIS) } }
        assertFalse(created.body().contains(server.token.reveal()))
    }

    @Test
    fun aWrongMethodAndAPlainGetOfTheEventsPathAnswerTheErrorBody() {
        val endpoint = AgentEndpoint()
        ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint).use { server ->
            val token = server.token.reveal()
            assertEquals(401, send(server, "PUT", "/v0/sessions", null).statusCode())
            val wrongMethod = send(server, "PUT", "/v0/sessions", token)
            assertEquals(405, wrongMethod.statusCode())
            assertTrue("\"method_not_allowed\"" in wrongMethod.body())
            assertEquals(401, send(server, "GET", "/v0/events", null).statusCode())
            val plain = send(server, "GET", "/v0/events", token)
            assertEquals(400, plain.statusCode())
            assertTrue("\"invalid_request\"" in plain.body())
        }
    }

    private companion object {
        const val IPV4 = 4
        const val WAIT_SECONDS = 10L
        const val CONNECT_MILLIS = 1000
    }
}
