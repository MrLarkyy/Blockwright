package dev.blockwright.agent.pack

import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicReference

/**
 * Reads a pack over http(s) with the JDK client: GET only, no cookies or credentials, redirects within the scheme
 * (the JDK refuses https to http and stops after a few hops). The body goes into a SHA-1 and a byte counter only.
 * A watchdog enforces the stall and deadline limits; cancelling closes the exchange.
 */
class HttpPackDownloader(private val headers: () -> Map<String, String> = { emptyMap() }) : PackDownloader {
    override fun download(url: String, sha1: String?, limits: PackLimits, cancel: PackCancel): PackDownloadResult {
        val client = HttpClient.newBuilder().connectTimeout(limits.connect).followRedirects(HttpClient.Redirect.NORMAL).build()
        val stream = AtomicReference<InputStream?>(null)
        val request = try {
            val builder = HttpRequest.newBuilder(URI(url)).GET().timeout(limits.deadline)
            runCatching(headers).getOrDefault(emptyMap()).forEach { (name, value) -> builder.header(name, value) }
            builder.build()
        } catch (_: IllegalArgumentException) {
            client.shutdownNow()
            return PackDownloadResult.Failed(PackFailure.IO_ERROR)
        }
        val future = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
        val abort = { abort(future, stream.get()) }
        PackWatchdog(limits, abort).use { watchdog ->
            cancel.onCancel(abort)
            return try {
                read(future, stream, watchdog, sha1, limits, cancel)
            } finally {
                abort()
                client.shutdownNow()
            }
        }
    }

    private fun read(
        future: CompletableFuture<HttpResponse<InputStream>>,
        stream: AtomicReference<InputStream?>,
        watchdog: PackWatchdog,
        sha1: String?,
        limits: PackLimits,
        cancel: PackCancel,
    ): PackDownloadResult {
        val failure = { fallback: String -> PackDownloadResult.Failed(if (cancel.cancelled) PackFailure.CANCELLED else watchdog.tripped ?: fallback) }
        try {
            val response = future.get()
            val body = response.body()
            stream.set(body)
            if (cancel.cancelled || watchdog.tripped != null) return failure(PackFailure.IO_ERROR)
            statusFailure(response.statusCode())?.let { return PackDownloadResult.Failed(it) }
            val length = response.headers().firstValueAsLong("Content-Length")
            if (length.isPresent && length.asLong > limits.maxBytes) return PackDownloadResult.Failed(PackFailure.TOO_LARGE)
            return digest(body, watchdog, sha1, limits, failure)
        } catch (e: ExecutionException) {
            return failure(causeReason(e.cause))
        } catch (_: CancellationException) {
            return failure(PackFailure.CANCELLED)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return failure(PackFailure.CANCELLED)
        }
    }

    private fun digest(
        body: InputStream,
        watchdog: PackWatchdog,
        sha1: String?,
        limits: PackLimits,
        failure: (String) -> PackDownloadResult.Failed,
    ): PackDownloadResult {
        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        try {
            while (true) {
                val read = body.read(buffer)
                if (read < 0) break
                total += read
                if (total > limits.maxBytes) return PackDownloadResult.Failed(PackFailure.TOO_LARGE)
                digest.update(buffer, 0, read)
                watchdog.progress()
            }
        } catch (e: IOException) {
            return failure(causeReason(e))
        }
        if (watchdog.tripped != null) return failure(PackFailure.IO_ERROR)
        if (sha1 != null && !HexFormat.of().formatHex(digest.digest()).equals(sha1, ignoreCase = true)) {
            return PackDownloadResult.Failed(PackFailure.HASH_MISMATCH)
        }
        return PackDownloadResult.Verified(total)
    }

    private fun statusFailure(status: Int): String? = when (status) {
        200 -> null
        in 300..399 -> PackFailure.REDIRECT_REFUSED
        else -> PackFailure.http(status)
    }

    private fun causeReason(cause: Throwable?): String = when {
        cause is HttpTimeoutException -> PackFailure.TIMEOUT
        cause is IOException && cause.message?.contains("redirect", ignoreCase = true) == true -> PackFailure.REDIRECT_REFUSED
        else -> PackFailure.IO_ERROR
    }

    private fun abort(future: CompletableFuture<*>, body: InputStream?) {
        future.cancel(true)
        runCatching { body?.close() }
    }

    private companion object {
        const val BUFFER_BYTES = 8192
    }
}
