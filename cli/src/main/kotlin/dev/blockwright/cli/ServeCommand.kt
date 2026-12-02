package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.api.ApiToken
import dev.blockwright.orchestrator.api.LocalApi
import dev.blockwright.orchestrator.api.LocalApiOptions
import java.io.PrintStream
import java.nio.file.Files

/**
 * `blockwright serve`: the HTTP API of this process on loopback until [stop] fires. Exit codes: 0 stopped, 1 startup
 * failure. The API and its clients are closed on every path including a stop of the JVM. A generated token is printed
 * once on stderr; a supplied one never.
 */
internal class ServeCommand(
    private val options: ServeOptions,
    private val err: PrintStream,
    private val stop: StopSignal,
    private val startApi: (ServeOptions) -> ApiServer = ::localApi,
) {
    private val resources = ReverseCloser { err.println("blockwright: $it") }

    fun run(): Int {
        val hook = Thread(resources::closeAll, "blockwright-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        return try {
            val api = startApi(options).let(resources::add)
            err.println("blockwright: API at http://${api.host}:${api.port}")
            if (options.token == null) err.println("blockwright: API token for this run: ${api.token.reveal()}")
            stop.await()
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

    private companion object {
        fun localApi(options: ServeOptions): ApiServer {
            val agent = options.agentJar ?: InstalledAgent.path()
            check(Files.isRegularFile(agent)) { "the agent jar '$agent' does not exist; pass --agent-jar" }
            val config = ApiConfig(port = options.port, token = options.token ?: ApiToken.generate())
            return LocalApi.start(LocalApiOptions(agent, BuildInfo.minecraftVersion, config = config))
        }
    }
}
