package dev.blockwright.serverrunner

import java.nio.file.Path
import kotlin.time.Duration

/** A running Velocity proxy and the owner of its process tree, ended like a [ServerProcess]. */
class VelocityProxy private constructor(private val owned: OwnedProcess, val port: Int) : AutoCloseable {
    val pid: Long = owned.pid
    val runDir: Path = owned.runDir
    val artifactDir: Path = owned.artifactDir
    val consoleLog: Path = owned.consoleLog

    internal val shutdownHookInstalled: Boolean get() = owned.shutdownHookInstalled

    /**
     * Proxy output from now on, line by line. The listener runs on the console thread: keep it short and never stop
     * the proxy or its network from it.
     */
    fun onLine(listener: (String) -> Unit) = owned.onLine(listener)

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
            readyTimeout: Duration,
            stopTimeout: Duration,
            keepRunDir: Boolean,
        ): VelocityProxy {
            val spec = OwnedProcessSpec(
                "Velocity proxy", "blockwright-velocity", "shutdown", ReadinessDetector::isVelocityReady, stopTimeout, keepRunDir,
            )
            return VelocityProxy(OwnedProcess.start(launcher, command, runDir, artifactDir, spec, readyTimeout), port)
        }
    }
}
