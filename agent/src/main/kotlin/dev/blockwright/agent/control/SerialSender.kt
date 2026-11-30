package dev.blockwright.agent.control

import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** java.net.http rejects a send while the previous one is incomplete, so every send waits for its predecessor. */
class SerialSender(private val socket: WebSocket) {
    private var tail: CompletableFuture<*> = CompletableFuture.completedFuture(socket)

    @Synchronized
    fun send(text: String): CompletableFuture<*> = chain { socket.sendText(text, true) }

    @Synchronized
    fun close(code: Int, reason: String): CompletableFuture<*> = chain { socket.sendClose(code, reason.take(MAX_REASON)) }

    /** Waits up to [timeout] milliseconds for everything queued so far; never throws. */
    fun flush(timeout: Long) {
        val last = synchronized(this) { tail }
        runCatching { last.get(timeout, TimeUnit.MILLISECONDS) }
    }

    private fun chain(next: () -> CompletableFuture<*>): CompletableFuture<*> {
        val queued = tail.handle { _, _ -> null }.thenCompose { next() }
        tail = queued
        return queued
    }

    private companion object {
        const val MAX_REASON = 100
    }
}
