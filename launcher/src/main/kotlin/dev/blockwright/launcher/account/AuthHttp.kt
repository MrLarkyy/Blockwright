package dev.blockwright.launcher.account

import dev.blockwright.launcher.launch.Secret
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodySubscribers
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The sign-in's HTTP: JDK client, no redirects, only the hosts of [endpoints], one 10 second deadline over headers and
 * body, and a response cap of 64 KiB. A failure names the host, never the request or the response.
 */
class AuthHttp(private val endpoints: AuthEndpoints = AuthEndpoints.DEFAULT, private val timeout: Duration = DEFAULT_TIMEOUT) {
    class Response(val status: Int, val body: JsonObject)

    private val client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build()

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
        return HttpRequest.newBuilder(uri).timeout(timeout).header("Accept", "application/json")
    }

    private fun send(builder: HttpRequest.Builder): Response {
        val request = builder.build()
        val host = request.uri().host
        val future = client.sendAsync(request) { BodySubscribers.fromSubscriber(CappedBody()) { it.result() } }
        try {
            val response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
            val capped = response.body()
            if (capped.tooLarge) throw AccountException("$host answered with too much data")
            return Response(response.statusCode(), parse(capped.bytes))
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw AccountException("could not reach $host", e)
        } catch (e: ExecutionException) {
            throw AccountException("could not reach $host", e.cause ?: e)
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw AccountException("interrupted while contacting $host", e)
        }
    }

    private class Capped(val bytes: ByteArray, val tooLarge: Boolean)

    /** Keeps at most [MAX_RESPONSE_BYTES]; anything past it is dropped and flagged. */
    private class CappedBody : Flow.Subscriber<List<ByteBuffer>> {
        private val buffer = ByteArrayOutputStream()
        private var tooLarge = false

        fun result() = Capped(buffer.toByteArray(), tooLarge)

        override fun onSubscribe(subscription: Flow.Subscription) = subscription.request(Long.MAX_VALUE)

        override fun onNext(item: List<ByteBuffer>) {
            for (chunk in item) {
                val size = chunk.remaining()
                if (tooLarge || buffer.size() + size > MAX_RESPONSE_BYTES) {
                    tooLarge = true
                    continue
                }
                val bytes = ByteArray(size)
                chunk.get(bytes)
                buffer.write(bytes)
            }
        }

        override fun onError(throwable: Throwable) = Unit

        override fun onComplete() = Unit
    }

    private fun parse(bytes: ByteArray): JsonObject =
        runCatching { Json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private companion object {
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(10)
        const val MAX_RESPONSE_BYTES = 64 * 1024
    }
}
