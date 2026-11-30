package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.time.TimeSource

/**
 * The HTTP API over a real client against a real Paper server: create a session, wait for `ready`, chat, read the
 * player, end it and see the client process gone. Runs only in `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class ApiRealClientIntegrationTest {
    private val http = HttpClient.newHttpClient()

    private fun call(server: ApiServer, method: String, path: String, body: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}$path"))
            .header("Authorization", "Bearer ${server.token.reveal()}")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .also { builder -> body?.let { builder.header("Content-Type", "application/json") } }
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun field(json: String, name: String): String? = Regex("\"$name\":\"?([^\",}]*)").find(json)?.groupValues?.get(1)

    private fun eventually(what: String, probe: () -> Boolean) {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < RealClients.JOIN_TIMEOUT) {
            if (probe()) return
            Thread.sleep(POLL_MILLIS)
        }
        error("timed out waiting for $what")
    }

    @Test
    fun aSessionOverTheApiDrivesARealClientAndEndingItStopsTheProcess() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        RealClients.startServer("api-real").use { game ->
            val lines = java.util.concurrent.CopyOnWriteArrayList<String>()
            game.onLine { lines += it }
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("api-real/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val created = call(server, "POST", "/v0/sessions", """{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$USER"}""")
                assertEquals(201, created.statusCode(), created.body())
                val id = checkNotNull(field(created.body(), "id"))

                eventually("the session to be ready") { field(call(server, "GET", "/v0/sessions/$id").body(), "state") == "ready" }
                val pid = checkNotNull(field(call(server, "GET", "/v0/clients").body(), "pid")).toLong()
                assertTrue(RealClients.isAlive(pid))

                assertEquals(200, call(server, "POST", "/v0/sessions/$id/actions/chat", """{"message":"bw-api-hello"}""").statusCode())
                eventually("the chat line on the server") { lines.any { "bw-api-hello" in it && USER in it } }
                val player = call(server, "GET", "/v0/sessions/$id/state/player")
                assertEquals(200, player.statusCode(), player.body())
                assertEquals(USER, field(player.body(), "name"))

                assertEquals(202, call(server, "DELETE", "/v0/sessions/$id").statusCode())
                eventually("the client process to be gone") { !RealClients.isAlive(pid) }
                assertFalse(RealClients.isAlive(pid))
            }
        }
    }

    private companion object {
        const val USER = "bw_api"
        const val POLL_MILLIS = 500L
    }
}
