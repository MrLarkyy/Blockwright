package dev.blockwright.mcp

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.TimeSource

/**
 * The MCP tools over a real client against a real Paper server: create a session, wait for `ready`, chat, read the
 * player, end it and see the client process gone. Runs only in `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class McpRealClientIntegrationTest {
    private suspend fun Client.text(name: String, arguments: Map<String, Any?> = emptyMap()): String {
        val result = callTool(name, arguments)
        val text = (result.content.single() as TextContent).text
        assertFalse(result.isError == true, "$name: $text")
        return text
    }

    private fun field(json: String, name: String): String? = Regex("\"$name\":\"?([^\",}]*)").find(json)?.groupValues?.get(1)

    private suspend fun eventually(what: String, probe: suspend () -> Boolean) {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < RealClients.JOIN_TIMEOUT) {
            if (probe()) return
            delay(POLL_MILLIS)
        }
        error("timed out waiting for $what")
    }

    @Test
    fun aModelDrivesARealClientThroughTheToolsAndEndingTheSessionStopsTheProcess() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        RealClients.startServer("mcp-real").use { game ->
            val lines = CopyOnWriteArrayList<String>()
            game.onLine { lines += it }
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("mcp-real/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { api ->
                ApiClient(URI("http://127.0.0.1:${api.port}"), api.token.reveal()).use { apiClient ->
                    val token = McpToken.generate()
                    val mcp = runBlocking { BlockwrightMcpServer.connect(apiClient) }
                    McpHttpServer(mcp.build(), token).use { server ->
                        val http = HttpClient(CIO) { install(SSE) }
                        try {
                            runBlocking { drive(http.mcpStreamableHttp(server.url) { header("Authorization", "Bearer ${token.reveal()}") }, game.port, lines) }
                        } finally {
                            http.close()
                        }
                    }
                }
            }
        }
    }

    private suspend fun drive(client: Client, gamePort: Int, lines: List<String>) {
        try {
            val created = client.text("create_session", mapOf("server" to mapOf("host" to "127.0.0.1", "port" to gamePort), "username" to USER))
            val id = checkNotNull(field(created, "id"))
            eventually("the session to be ready") { field(client.text("get_session", mapOf("sessionId" to id)), "state") == "ready" }
            val pid = checkNotNull(field(client.text("list_clients"), "pid")).toLong()
            assertTrue(RealClients.isAlive(pid))

            client.text("send_chat", mapOf("sessionId" to id, "message" to "bw-mcp-hello"))
            eventually("the chat line on the server") { lines.any { "bw-mcp-hello" in it && USER in it } }
            assertEquals(USER, field(client.text("get_player_state", mapOf("sessionId" to id)), "name"))

            client.text("end_session", mapOf("sessionId" to id))
            eventually("the client process to be gone") { !RealClients.isAlive(pid) }
        } finally {
            client.close()
        }
    }

    private companion object {
        const val USER = "bw_mcp"
        const val POLL_MILLIS = 500L
    }
}
