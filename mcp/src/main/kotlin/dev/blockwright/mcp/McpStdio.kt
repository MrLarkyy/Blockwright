package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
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
     * Serves [server] until [input] ends or fails, then closes it; returns once the server is closed. The input signals
     * its own end because the transport's close callback was seen to go missing after an end on a piped stdin.
     */
    fun serve(server: Server, input: InputStream, output: OutputStream) {
        runBlocking {
            val ended = CompletableDeferred<Unit>()
            val watched = EndWatchingInput(input) { ended.complete(Unit) }
            val transport = StdioServerTransport(watched.asSource().buffered(), output.asSink().buffered())
            transport.onClose { ended.complete(Unit) }
            server.createSession(transport)
            ended.await()
            server.close()
        }
    }
}
