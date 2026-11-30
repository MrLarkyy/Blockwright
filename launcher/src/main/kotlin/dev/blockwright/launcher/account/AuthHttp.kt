package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * The sign-in's HTTP: JDK client, no redirects, only the hosts of [endpoints], a 10 second timeout and a response
 * cap of 64 KiB. A failure names the host, never the request or the response.
 */
class AuthHttp(private val endpoints: AuthEndpoints = AuthEndpoints.DEFAULT) {
    class Response(val status: Int, val body: JsonObject)

    private val client = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build()

    fun postForm(uri: URI, fields: Map<String, String>): Response {
        val body = fields.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        return send(request(uri).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)))
    }

    fun postJson(uri: URI, body: JsonObject): Response =
        send(request(uri).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())))

    fun get(uri: URI, bearer: Secret): Response =
        send(request(uri).header("Authorization", "Bearer ${bearer.reveal()}").GET())

    private fun request(uri: URI): HttpRequest.Builder {
        if (!endpoints.permits(uri)) throw AccountException("refused to contact ${uri.host}")
        return HttpRequest.newBuilder(uri).timeout(TIMEOUT).header("Accept", "application/json")
    }

    private fun send(builder: HttpRequest.Builder): Response {
        val request = builder.build()
        val host = request.uri().host
        try {
            val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            val bytes = response.body().use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
            if (bytes.size > MAX_RESPONSE_BYTES) throw AccountException("$host answered with too much data")
            return Response(response.statusCode(), parse(bytes))
        } catch (e: IOException) {
            throw AccountException("could not reach $host", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw AccountException("interrupted while contacting $host", e)
        }
    }

    private fun parse(bytes: ByteArray): JsonObject =
        runCatching { Json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private companion object {
        val TIMEOUT: Duration = Duration.ofSeconds(10)
        const val MAX_RESPONSE_BYTES = 64 * 1024
    }
}
