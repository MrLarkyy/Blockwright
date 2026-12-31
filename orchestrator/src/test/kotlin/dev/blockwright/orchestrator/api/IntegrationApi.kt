package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.launch.RealClients
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.TimeSource

/** The HTTP API as the real-client integration tests drive it; every answer body is kept in [answers] for leak scans. */
class IntegrationApi(private val server: ApiServer) {
    private val http = HttpClient.newHttpClient()

    val answers = CopyOnWriteArrayList<String>()

    fun call(method: String, path: String, body: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}$path"))
            .header("Authorization", "Bearer ${server.token.reveal()}")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .also { builder -> body?.let { builder.header("Content-Type", "application/json") } }
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString()).also { answers += it.body() }
    }

    /** A screenshot as raw bytes; [query] is the query string without the leading `?`. A first shot reloads the render assets. */
    fun screenshot(id: String, query: String): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}/v0/sessions/$id/screenshot?$query"))
            .header("Authorization", "Bearer ${server.token.reveal()}")
            .timeout(java.time.Duration.ofSeconds(SCREENSHOT_TIMEOUT_SECONDS))
            .GET()
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray())
    }

    fun json(path: String): JsonObject = Json.parseToJsonElement(call("GET", path).body()).jsonObject

    fun create(body: String): JsonObject {
        val created = call("POST", "/v0/sessions", body)
        check(created.statusCode() == 201) { "create answered ${created.statusCode()}: ${created.body()}" }
        return Json.parseToJsonElement(created.body()).jsonObject
    }

    fun session(id: String): JsonObject = json("/v0/sessions/$id")

    fun events(id: String): List<JsonObject> = json("/v0/sessions/$id/events").getValue("events").jsonArray.map { it.jsonObject }

    /** The pid of the pooled client behind each session id. */
    fun pids(): Map<String, Long> {
        val clients: JsonArray = Json.parseToJsonElement(call("GET", "/v0/clients").body()).jsonArray
        return clients.map { it.jsonObject }
            .filter { it["session"] != null && it["pid"] != null }
            .associate { it.getValue("session").jsonPrimitive.content to it.getValue("pid").jsonPrimitive.content.toLong() }
    }

    fun awaitReady(id: String, within: Duration = RealClients.JOIN_TIMEOUT): JsonObject {
        val session = await(id, within) { it.str("state") == "ready" || it.str("state") == "ended" }
        check(session.str("state") == "ready") { "session $id ended before it was ready: $session" }
        return session
    }

    fun awaitEnded(id: String, within: Duration): JsonObject = await(id, within) { it.str("state") == "ended" }

    private fun await(id: String, within: Duration, done: (JsonObject) -> Boolean): JsonObject {
        val started = TimeSource.Monotonic.markNow()
        while (true) {
            val session = session(id)
            if (done(session)) return session
            check(started.elapsedNow() < within) { "session $id still ${session.str("state")} after $within" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private companion object {
        const val POLL_MILLIS = 500L
        const val SCREENSHOT_TIMEOUT_SECONDS = 150L
    }
}

fun JsonObject.str(name: String): String? = this[name]?.jsonPrimitive?.content
