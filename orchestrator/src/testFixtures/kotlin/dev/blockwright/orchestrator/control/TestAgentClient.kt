package dev.blockwright.orchestrator.control

import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.message.ControlMessage
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A stand-in for the agent: the JDK WebSocket client, with what arrived kept for the test to read. */
class TestAgentClient private constructor(private val socket: WebSocket, private val frames: LinkedBlockingQueue<String>, val closed: CompletableFuture<Int>) {
    fun send(message: ControlMessage) = sendRaw(ProtocolCodec.encode(message))

    fun sendRaw(text: String) {
        socket.sendText(text, true).get(WAIT_SECONDS, TimeUnit.SECONDS)
    }

    fun next(): ControlMessage = ((ProtocolCodec.decode(nextRaw()) as Decoded.Message).message)

    fun nextRaw(): String = checkNotNull(frames.poll(WAIT_SECONDS, TimeUnit.SECONDS)) { "no frame within $WAIT_SECONDS s" }

    fun close(code: Int = 1000) {
        socket.sendClose(code, "test").get(WAIT_SECONDS, TimeUnit.SECONDS)
    }

    fun abort() = socket.abort()

    companion object {
        const val WAIT_SECONDS = 10L

        /** The failed upgrade's HTTP status when the server refuses it, else the connected client. */
        fun connect(uri: URI, token: String?): Result<TestAgentClient> {
            val frames = LinkedBlockingQueue<String>()
            val closed = CompletableFuture<Int>()
            val partial = StringBuilder()
            val listener = object : WebSocket.Listener {
                override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                    partial.append(data)
                    if (last) {
                        frames.add(partial.toString())
                        partial.setLength(0)
                    }
                    webSocket.request(1)
                    return null
                }

                override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
                    closed.complete(statusCode)
                    return null
                }

                override fun onError(webSocket: WebSocket, error: Throwable) {
                    closed.complete(ABORTED)
                }
            }
            val builder = HttpClient.newHttpClient().newWebSocketBuilder()
            token?.let { builder.header("Authorization", it) }
            return runCatching { builder.buildAsync(uri, listener).get(WAIT_SECONDS, TimeUnit.SECONDS) }
                .map { socket ->
                    socket.request(1)
                    TestAgentClient(socket, frames, closed)
                }
        }

        const val ABORTED = -1
    }
}
