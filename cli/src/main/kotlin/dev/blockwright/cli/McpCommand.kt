package dev.blockwright.cli

import dev.blockwright.mcp.ApiClient
import dev.blockwright.mcp.BlockwrightMcpServer
import dev.blockwright.mcp.McpHttpServer
import dev.blockwright.mcp.McpStdio
import dev.blockwright.mcp.McpToken
import dev.blockwright.orchestrator.api.LocalApi
import dev.blockwright.orchestrator.api.LocalApiOptions
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.runBlocking
import java.io.OutputStream
import java.io.PrintStream
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `blockwright mcp`: the MCP tools over stdio or loopback HTTP, in front of a remote API or, by default, one started
 * in this process. Everything opened is closed once, in reverse order (MCP side, API client, API), whether stdin ends,
 * startup fails or the JVM is told to stop.
 */
class McpCommand(
    private val options: McpOptions,
    private val protocolOut: OutputStream,
    private val err: PrintStream,
) {
    private val opened = CopyOnWriteArrayList<AutoCloseable>()
    private val closed = AtomicBoolean()

    fun run(): Int {
        Runtime.getRuntime().addShutdownHook(Thread(::closeAll, "blockwright-shutdown"))
        return try {
            serve()
            BlockwrightCli.EXIT_OK
        } catch (e: Exception) {
            err.println("blockwright: ${e.message ?: e.javaClass.simpleName}")
            BlockwrightCli.EXIT_STARTUP_FAILURE
        } finally {
            closeAll()
        }
    }

    private fun serve() {
        val (apiUrl, bearer) = openApi()
        val api = ApiClient(apiUrl, bearer).also { opened += it }
        val server = runBlocking { BlockwrightMcpServer.connect(api) }.build()
        if (options.http) {
            serveHttp(server)
        } else {
            McpStdio.serve(server, System.`in`, protocolOut)
        }
    }

    private fun openApi(): Pair<URI, String> {
        options.apiUrl?.let { return it to checkNotNull(options.apiToken) }
        val agent = options.agentJar ?: InstalledAgent.path()
        check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
        val local = LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion)).also { opened += it }
        return URI("http://${local.host}:${local.port}") to local.token.reveal()
    }

    private fun serveHttp(server: Server) {
        val token = options.mcpToken ?: McpToken.generate()
        val http = McpHttpServer(server, token, port = options.port).also { opened += it }
        err.println("blockwright: MCP server at ${http.url}")
        if (options.mcpToken == null) err.println("blockwright: bearer token for this run: ${token.reveal()}")
        CountDownLatch(1).await()
    }

    private fun closeAll() {
        if (!closed.compareAndSet(false, true)) return
        opened.reversed().forEach { resource ->
            try {
                resource.close()
            } catch (e: Exception) {
                err.println("blockwright: closing failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }
}
