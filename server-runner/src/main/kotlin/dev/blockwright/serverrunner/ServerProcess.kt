package dev.blockwright.serverrunner

import java.nio.file.Path
import kotlin.time.Duration

/**
 * A running Paper server and the owner of its process tree: [stop] (or [close]) ends it gracefully, kills it with
 * its descendants after the stop timeout, keeps the logs in the artefact directory and removes the run directory.
 * If the owner never stops it, a JVM shutdown hook kills the tree, keeps latest.log and removes the run directory;
 * a hard kill of the owning JVM runs no hook and can leave both behind.
 */
class ServerProcess private constructor(
    private val owned: OwnedProcess,
    val port: Int,
    rconClient: RconClient,
) : AutoCloseable {
    val pid: Long = owned.pid
    val runDir: Path = owned.runDir
    val artifactDir: Path = owned.artifactDir
    val consoleLog: Path = owned.consoleLog

    private val serverConsole = ServerConsole(rconClient)

    internal val shutdownHookInstalled: Boolean get() = owned.shutdownHookInstalled

    /**
     * Server output from now on, line by line. The listener runs on the console thread: keep it short and never stop
     * the server or its network from it.
     */
    fun onLine(listener: (String) -> Unit) = owned.onLine(listener)

    /**
     * Runs one console command over RCON and returns the server's output and verdict. Fails with
     * [ServerRunnerException] when the server cannot be reached, including after [stop].
     */
    fun console(command: String): ConsoleResult {
        if (owned.stopping) throw ServerRunnerException("the server is stopped")
        return serverConsole.run(command)
    }

    fun op(name: String): ConsoleResult = console("op ${PlayerName.require(name)}")

    fun deop(name: String): ConsoleResult = console("deop ${PlayerName.require(name)}")

    /** Runs the setup commands in order and stops at the first one that is not [ConsoleStatus.OK]. */
    fun setup(setup: ServerSetup): List<ConsoleResult> {
        val results = mutableListOf<ConsoleResult>()
        for (command in setup.commands()) {
            val result = console(command)
            results += result
            if (result.status != ConsoleStatus.OK) throw ServerSetupException(result, results.toList())
        }
        return results
    }

    fun stop(): ServerRunResult = owned.stop()

    internal fun onShutdown() = owned.onShutdown()

    override fun close() {
        stop()
    }

    companion object {
        /** Launches [command] in [runDir] and waits for readiness; on any failure nothing is left running. */
        internal fun start(
            launcher: ProcessLauncher,
            command: List<String>,
            runDir: Path,
            artifactDir: Path,
            port: Int,
            rcon: RconEndpoint,
            readyTimeout: Duration,
            stopTimeout: Duration,
            keepRunDir: Boolean,
        ): ServerProcess {
            val rconClient = RconClient(rcon)
            val spec = OwnedProcessSpec("Paper server", "blockwright-paper", "stop", ReadinessDetector::isReady, stopTimeout, keepRunDir)
            val owned = OwnedProcess.start(launcher, command, runDir, artifactDir, spec, readyTimeout, rconClient::close)
            return ServerProcess(owned, port, rconClient)
        }
    }
}
