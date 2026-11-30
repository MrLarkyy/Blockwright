package dev.blockwright.mcp

import kotlinx.coroutines.future.await
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * The HTTP API as the adapter's only way to the clients: one request per call, bearer token on each, redirects never
 * followed. The API owns the timeouts of its operations, so the read side here only has a generous ceiling.
 */
class ApiClient(baseUrl: URI, private val bearer: String) : AutoCloseable {
    private val base = baseUrl.toString().trimEnd('/')
    private val http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build()

    /** The API's own OpenAPI document. */
    suspend fun openApi(): ApiResponse = send("GET", OPEN_API_PATH, null)

    /** Makes the one request [input] stands for; an [IOException] means the API did not answer. */
    suspend fun call(operation: ApiOperation, input: ToolInput): ApiResponse = send(operation.method, input.target, input.body)

    private suspend fun send(method: String, target: String, body: String?): ApiResponse {
        val request = HttpRequest.newBuilder(URI.create(base + target))
            .timeout(RESPONSE_CEILING)
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json, image/*")
            .also { if (body != null) it.header("Content-Type", "application/json") }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        val response = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).await()
        return ApiResponse(response.statusCode(), response.headers().firstValue("Content-Type").orElse(null), response.body())
    }

    override fun close() = http.shutdownNow()

    override fun toString(): String = "ApiClient($base)"

    private companion object {
        const val OPEN_API_PATH = "/v0/openapi.json"
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)
        val RESPONSE_CEILING: Duration = Duration.ofMinutes(30)
    }
}
