package dev.blockwright.mcp

import dev.blockwright.protocol.LoopbackHosts
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.contentLength
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The MCP server over streamable HTTP, on this machine only and behind a bearer token. The SDK refuses requests whose
 * `Host` or `Origin` is not a loopback name (403); the token and the body size are checked ahead of it. Chunked bodies
 * carry no length to check and keep the SDK's own cap.
 */
class McpHttpServer(
    private val server: Server,
    val token: McpToken,
    host: String = DEFAULT_HOST,
    port: Int = 0,
) : AutoCloseable {
    private val engine = run {
        require(LoopbackHosts.isLoopback(host)) { "the MCP server binds to this machine only, not '$host'" }
        embeddedServer(CIO, port = port, host = host) { mcpModule() }
    }
    private val closed = AtomicBoolean()

    init {
        try {
            engine.start(wait = false)
        } catch (e: Throwable) {
            closeQuietly(e)
            throw e
        }
    }

    val host: String = host

    /** The port the server listens on, also when it was asked for 0. */
    val port: Int = runBlocking { engine.engine.resolvedConnectors().first().port }

    val url: String get() = "http://$host:$port$PATH"

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            engine.stop(GRACE_MILLIS, TIMEOUT_MILLIS)
        } finally {
            runBlocking { server.close() }
        }
    }

    private fun closeQuietly(cause: Throwable) {
        try {
            close()
        } catch (e: Exception) {
            cause.addSuppressed(e)
        }
    }

    private fun Application.mcpModule() {
        guard()
        mcpStreamableHttp(path = PATH, maxSessions = MAX_SESSIONS) { server }
    }

    private fun Application.guard() {
        intercept(ApplicationCallPipeline.Plugins) {
            val presented = call.request.header(HttpHeaders.Authorization)?.takeIf { it.startsWith(BEARER) }?.substring(BEARER.length)
            if (presented == null || !token.matches(presented)) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
                call.respondText(UNAUTHORIZED_BODY, ContentType.Application.Json, HttpStatusCode.Unauthorized)
                finish()
            } else if ((call.request.contentLength() ?: 0L) > MAX_BODY_BYTES) {
                call.respondText(TOO_LARGE_BODY, ContentType.Application.Json, HttpStatusCode.PayloadTooLarge)
                finish()
            }
        }
    }

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val PATH = "/mcp"
        const val MAX_BODY_BYTES = 64 * 1024L
        private const val MAX_SESSIONS = 16
        private const val BEARER = "Bearer "
        private const val GRACE_MILLIS = 100L
        private const val TIMEOUT_MILLIS = 1000L
        private const val UNAUTHORIZED_BODY = """{"error":{"code":"unauthorized","message":"a valid bearer token is required"}}"""
        private const val TOO_LARGE_BODY = """{"error":{"code":"payload_too_large","message":"the request body is over $MAX_BODY_BYTES bytes"}}"""
    }
}
