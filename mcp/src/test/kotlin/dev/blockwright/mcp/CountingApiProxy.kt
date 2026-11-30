package dev.blockwright.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Forwards every request to the real API unchanged and records `METHOD target`, so a test can count what the adapter sent. */
class CountingApiProxy(private val upstreamPort: Int) : AutoCloseable {
    private val seen = CopyOnWriteArrayList<String>()
    private val http = HttpClient.newHttpClient()
    private val pool = Executors.newCachedThreadPool { runnable -> Thread(runnable).also { it.isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange -> forward(exchange) }
        executor = pool
        start()
    }

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    val requests: List<String> get() = seen.toList()

    private fun forward(exchange: HttpExchange) {
        exchange.use {
            val target = exchange.requestURI.rawPath + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            seen += "${exchange.requestMethod} $target"
            val body = exchange.requestBody.readAllBytes()
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$upstreamPort$target"))
                .method(exchange.requestMethod, if (body.isEmpty()) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofByteArray(body))
                .also { builder ->
                    exchange.requestHeaders.forEach { (name, values) ->
                        if (name.lowercase() in FORWARDED) values.forEach { builder.header(name, it) }
                    }
                }
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
            response.headers().firstValue("Content-Type").ifPresent { exchange.responseHeaders.add("Content-Type", it) }
            val length = if (response.body().isEmpty()) -1L else response.body().size.toLong()
            exchange.sendResponseHeaders(response.statusCode(), length)
            if (length >= 0) exchange.responseBody.write(response.body())
        }
    }

    override fun close() {
        server.stop(0)
        pool.shutdownNow()
        http.shutdownNow()
    }

    private companion object {
        val FORWARDED = setOf("authorization", "content-type", "accept")
    }
}
