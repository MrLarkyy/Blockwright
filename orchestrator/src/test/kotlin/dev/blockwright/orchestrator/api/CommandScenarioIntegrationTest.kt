package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.serverrunner.ConsoleStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.TimeSource

/**
 * The command scenario of `docs/scenario-steps.md` against real Paper and a real client: a non-op is told it lacks
 * permission, an op's command runs and shows in the player state, a command with a system message answers, suggestions come from the
 * client's command tree, and system messages arrive as events. Runs only in `integrationTest` with the user's
 * `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class CommandScenarioIntegrationTest {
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

    private fun listen(server: ApiServer, id: String, into: MutableList<String>): WebSocket {
        val listener = object : WebSocket.Listener {
            private val partial = StringBuilder()

            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                partial.append(data)
                if (last) {
                    into += partial.toString()
                    partial.setLength(0)
                }
                webSocket.request(1)
                return null
            }
        }
        return http.newWebSocketBuilder()
            .header("Authorization", "Bearer ${server.token.reveal()}")
            .buildAsync(URI("ws://127.0.0.1:${server.port}/v0/events?session=$id"), listener)
            .get()
            .also { it.request(1) }
    }

    @Test
    fun commandsAreJudgedByTheServerAndSuggestionsComeFromTheClient() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        RealClients.startServer("command-scenario").use { game ->
            val lines = CopyOnWriteArrayList<String>()
            game.onLine { lines += it }
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("command-scenario/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val created = call(server, "POST", "/v0/sessions", """{"server":{"host":"127.0.0.1","port":${game.port}},"username":"$USER"}""")
                assertEquals(201, created.statusCode(), created.body())
                val id = checkNotNull(field(created.body(), "id"))
                eventually("the session to be ready") { field(call(server, "GET", "/v0/sessions/$id").body(), "state") == "ready" }
                val events = CopyOnWriteArrayList<String>()
                val socket = listen(server, id, events)
                val command = "/v0/sessions/$id/actions/command"

                val started = TimeSource.Monotonic.markNow()
                val denied = call(server, "POST", command, """{"command":"gamemode creative","feedbackTicks":100}""")
                assertEquals(200, denied.statusCode(), denied.body())
                assertEquals("no_permission", field(denied.body(), "status"), denied.body())
                assertTrue(started.elapsedNow().inWholeSeconds < DENIED_WITHIN_SECONDS, "the answer took ${started.elapsedNow()}")

                assertEquals(ConsoleStatus.OK, game.op(USER).status)
                eventually("the command tree to include gamemode") {
                    field(call(server, "POST", "$command", """{"command":"gamemode creative","feedbackTicks":100}""").body(), "status") == "ok"
                }
                eventually("the player in creative mode") { field(call(server, "GET", "/v0/sessions/$id/state/player").body(), "gameMode") == "creative" }

                val listed = call(server, "POST", command, """{"command":"list","feedbackTicks":100}""")
                assertEquals("ok", field(listed.body(), "status"), listed.body())

                val suggested = call(server, "POST", "/v0/sessions/$id/actions/suggest", """{"text":"gamemode "}""")
                assertEquals(200, suggested.statusCode(), suggested.body())
                assertTrue(suggested.body().contains("creative"), suggested.body())

                assertEquals(200, call(server, "POST", "/v0/sessions/$id/actions/chat", """{"message":"bw-scenario-hello"}""").statusCode())
                eventually("the chat line on the server") { lines.any { "bw-scenario-hello" in it && USER in it } }
                eventually("a system_message event") { events.any { "\"system_message\"" in it } }

                socket.sendClose(WebSocket.NORMAL_CLOSURE, "done")
                assertEquals(202, call(server, "DELETE", "/v0/sessions/$id").statusCode())
            }
        }
    }

    private companion object {
        const val USER = "bw_scenario"
        const val POLL_MILLIS = 500L
        const val DENIED_WITHIN_SECONDS = 11
    }
}
