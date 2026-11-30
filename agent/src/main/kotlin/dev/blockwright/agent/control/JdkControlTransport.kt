package dev.blockwright.agent.control

import dev.blockwright.protocol.ProtocolCodec
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.Executors

/**
 * The JDK's WebSocket client on its own daemon thread: it never keeps the JVM alive, and what it runs (including a
 * shutdown request) uses a plain platform thread instead of the JDK's shared pools. The token goes only into the
 * upgrade request's `Authorization` header.
 */
class JdkControlTransport(private val uri: URI, private val token: String) : ControlTransport {
    @Volatile private var sender: SerialSender? = null

    fun connect(handler: ControlHandler) {
        val executor = Executors.newSingleThreadExecutor { task -> Thread.ofPlatform().daemon().name(THREAD_NAME).unstarted(task) }
        val client = HttpClient.newBuilder().executor(executor).connectTimeout(CONNECT_TIMEOUT).build()
        val listener = ControlListener(handler, ProtocolCodec.MAX_FRAME_BYTES) { sender = SerialSender(it) }
        client.newWebSocketBuilder()
            .header("Authorization", "Bearer $token")
            .connectTimeout(CONNECT_TIMEOUT)
            .buildAsync(uri, listener)
            .exceptionally { handler.onFailure(it); null }
    }

    override fun send(text: String) {
        sender?.send(text)
    }

    override fun close(code: Int, reason: String) {
        sender?.close(code, reason)
    }

    /** Close frame at JVM exit: waits at most [timeoutMillis] for it and for what was queued before. */
    fun closeAndFlush(code: Int, reason: String, timeoutMillis: Long) {
        val current = sender ?: return
        current.close(code, reason)
        current.flush(timeoutMillis)
    }

    private companion object {
        const val THREAD_NAME = "blockwright-control"
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
