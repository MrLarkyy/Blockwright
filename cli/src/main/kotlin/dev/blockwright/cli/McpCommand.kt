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
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintStream
import java.net.URI
import java.nio.file.Files

/**
 * `blockwright mcp`: the MCP tools over stdio or loopback HTTP, in front of a remote API or, by default, one started
 * in this process. Everything opened is closed once, in reverse order (MCP side, API client, API), whether stdin ends,
 * startup fails or the JVM is told to stop. Exit codes: 0 stdin ended (stdio) or Ctrl+C/SIGTERM (`--http`), 1 startup
 * failure. [stopSignal] is made only for `--http`.
 */
internal class McpCommand(
    private val options: McpOptions,
    private val protocolIn: InputStream,
    private val protocolOut: OutputStream,
    private val err: PrintStream,
    private val stopSignal: () -> StopSignal = ::StopSignal,
) {
    private val resources = ReverseCloser { err.println("blockwright: $it") }

    fun run(): Int {
        val hook = Thread(resources::closeAll, "blockwright-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        return try {
            serve()
            BlockwrightCli.EXIT_OK
        } catch (e: Exception) {
            err.println("blockwright: ${e.message ?: e.javaClass.simpleName}")
            BlockwrightCli.EXIT_STARTUP_FAILURE
        } finally {
            resources.closeAll()
            try {
                Runtime.getRuntime().removeShutdownHook(hook)
            } catch (_: IllegalStateException) {
                // already shutting down: the hook is the one running
            }
        }
    }

    private fun serve() {
        val (apiUrl, bearer) = openApi()
        val api = ApiClient(apiUrl, bearer).let(resources::add)
        val server = runBlocking { BlockwrightMcpServer.connect(api) }.build()
        if (options.http) {
            serveHttp(server)
        } else {
            McpStdio.serve(server, protocolIn, protocolOut)
        }
    }

    private fun openApi(): Pair<URI, String> {
        options.apiUrl?.let { return it to checkNotNull(options.apiToken) }
        val agent = options.agentJar ?: InstalledAgent.path()
        check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
        val local = LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion)).let(resources::add)
        return URI("http://${local.host}:${local.port}") to local.token.reveal()
    }

    private fun serveHttp(server: Server) {
        val token = options.mcpToken ?: McpToken.generate()
        val http = McpHttpServer(server, token, port = options.port).let(resources::add)
        err.println("blockwright: MCP server at ${http.url}")
        if (options.mcpToken == null) err.println("blockwright: bearer token for this run: ${token.reveal()}")
        resources.add(stopSignal()).await()
    }
}
