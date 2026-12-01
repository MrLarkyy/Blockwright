package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.io.InputStream
import java.io.OutputStream

/** The MCP server over stdin and stdout: stdout carries JSON-RPC and nothing else. */
object McpStdio {
    /**
     * Takes the process's stdout for the transport and points `System.out` at stderr, so a stray print or a library
     * logging to stdout cannot corrupt the stream. Call it first, before the SDK, logging or the orchestrator load.
     */
    fun claimStdout(): OutputStream {
        val transportOut = System.out
        System.setOut(System.err)
        return transportOut
    }

    /**
     * Serves [server] until [input] ends or fails, then closes it; returns once the server is closed. The transport's
     * close callback is the normal finish: it runs once every message read is processed and answered. It was seen to go
     * missing after an end on a piped stdin, so the end of the input also starts a grace period after which serve closes
     * anyway; closing at once would cancel the answer to the last request. Closing the server is bounded by the same
     * period: it was seen to block for good after the input had ended.
     */
    fun serve(server: Server, input: InputStream, output: OutputStream) {
        runBlocking {
            val ended = CompletableDeferred<Unit>()
            val inputEnded = CompletableDeferred<Unit>()
            val watched = EndWatchingInput(input) { inputEnded.complete(Unit) }
            val transport = StdioServerTransport(watched.asSource().buffered(), output.asSink().buffered())
            transport.onClose { ended.complete(Unit) }
            server.createSession(transport)
            val grace = launch {
                inputEnded.await()
                delay(CLOSE_GRACE_MILLIS)
                ended.complete(Unit)
            }
            System.err.println("DBG created")
            ended.await()
            System.err.println("DBG ended inputEnded=${inputEnded.isCompleted}")
            grace.cancel()
            withTimeoutOrNull(CLOSE_GRACE_MILLIS) { server.close() }
            System.err.println("DBG closed")
        }
    }

    private const val CLOSE_GRACE_MILLIS = 5_000L
}
