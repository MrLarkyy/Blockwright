package dev.blockwright.orchestrator.control

import dev.blockwright.launcher.launch.ControlEndpoint
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.ProtocolVersion
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.util.AttributeKey
import kotlinx.coroutines.runBlocking
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The orchestrator's side of the control channel: a loopback-only WebSocket server. [expect] issues the endpoint and
 * token for one client launch; the agent's upgrade must carry that token (checked before the upgrade: 401 otherwise,
 * 409 when the token was already used). Frames are capped at [ProtocolCodec.MAX_FRAME_BYTES].
 */
class AgentEndpoint internal constructor(private val supportedVersion: Int, port: Int) : AutoCloseable {
    constructor(port: Int = 0) : this(ProtocolVersion.CURRENT, port)

    private val expectations = CopyOnWriteArrayList<Expectation>()
    private val server = embeddedServer(CIO, port = port, host = HOST) {
        install(WebSockets) {
            maxFrameSize = ProtocolCodec.MAX_FRAME_BYTES.toLong()
        }
        intercept(ApplicationCallPipeline.Plugins) {
            if (call.request.path() != PATH) return@intercept
            when (val admitted = admit(call.request.header(HttpHeaders.Authorization))) {
                is Admission.Refused -> {
                    call.respond(admitted.status)
                    finish()
                }
                is Admission.Admitted -> call.attributes.put(EXPECTATION, admitted.expectation)
            }
        }
        routing {
            webSocket(PATH) { AgentSocket(AgentHandshake(supportedVersion), call.attributes[EXPECTATION]).serve(this) }
        }
    }

    val port: Int

    init {
        server.start(wait = false)
        this.port = runBlocking { server.engine.resolvedConnectors().first().port }
    }

    internal val pendingExpectations: Int get() = expectations.size

    /**
     * The endpoint and token to give one client; the future completes when that client's agent has said hello. */
    fun expect(): Pair<ControlEndpoint, CompletableFuture<AgentLink>> {
        val token = ControlEndpoint.newToken()
        val link = CompletableFuture<AgentLink>()
        val expectation = Expectation(token, link)
        expectations += expectation
        link.whenComplete { _, _ -> expectations.remove(expectation) }
        return ControlEndpoint(URI("ws://$HOST:$port$PATH"), token) to link
    }

    override fun close() {
        server.stop(GRACE_MILLIS, TIMEOUT_MILLIS)
        expectations.toList().forEach { it.link.completeExceptionally(AgentRefusedException("the control endpoint was closed")) }
    }

    private sealed interface Admission {
        class Admitted(val expectation: Expectation) : Admission

        class Refused(val status: HttpStatusCode) : Admission
    }

    private fun admit(authorization: String?): Admission {
        val presented = authorization?.takeIf { it.startsWith(BEARER) }?.substring(BEARER.length) ?: return Admission.Refused(HttpStatusCode.Unauthorized)
        val match = expectations.fold<Expectation, Expectation?>(null) { found, candidate -> if (candidate.matches(presented)) candidate else found }
            ?: return Admission.Refused(HttpStatusCode.Unauthorized)
        return if (match.claim()) Admission.Admitted(match) else Admission.Refused(HttpStatusCode.Conflict)
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val PATH = "/agent"
        const val BEARER = "Bearer "
        const val GRACE_MILLIS = 100L
        const val TIMEOUT_MILLIS = 1000L
        val EXPECTATION = AttributeKey<Expectation>("blockwright.expectation")
    }
}
