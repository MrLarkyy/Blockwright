package dev.blockwright.mcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.channels.Channels
import java.nio.channels.Pipe
import kotlin.concurrent.thread

/** The adapter over the real API and fake clients, driven by the SDK's own client over both transports. */
class McpSessionIntegrationTest {
    @Test
    fun aModelDrivesASessionOverStreamableHttp() {
        McpStack().use { stack ->
            val token = McpToken.of("h".repeat(40))
            McpHttpServer(stack.newServer(), token).use { server ->
                val http = HttpClient(CIO) { install(SSE) }
                try {
                    runBlocking {
                        val client = http.mcpStreamableHttp(server.url) { header("Authorization", "Bearer ${token.reveal()}") }
                        try {
                            McpScenario(client, stack).run()
                        } finally {
                            client.close()
                        }
                    }
                } finally {
                    http.close()
                }
            }
        }
    }

    @Test
    fun aModelDrivesASessionOverStdio() {
        McpStack().use { stack ->
            val toServer = Pipe.open()
            val toClient = Pipe.open()
            val server = thread(isDaemon = true, name = "mcp-stdio-server") {
                McpStdio.serve(stack.newServer(), Channels.newInputStream(toServer.source()), Channels.newOutputStream(toClient.sink()))
            }
            runBlocking {
                val client = Client(Implementation("test-client", "1"))
                client.connect(
                    StdioClientTransport(
                        Channels.newInputStream(toClient.source()).asSource().buffered(),
                        Channels.newOutputStream(toServer.sink()).asSink().buffered(),
                    ),
                )
                McpScenario(client, stack).run()
                client.close()
            }
            toServer.sink().close()
            server.join(CLOSE_MILLIS)
            assertEquals(false, server.isAlive, "the server must return once its input ends")
        }
    }

    private companion object {
        const val CLOSE_MILLIS = 10_000L
    }
}
