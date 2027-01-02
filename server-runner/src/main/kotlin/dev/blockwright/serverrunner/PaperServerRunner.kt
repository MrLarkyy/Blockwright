package dev.blockwright.serverrunner

import dev.blockwright.serverrunner.fill.FillApiClient
import java.nio.file.Path

/**
 * Starts throwaway Paper test servers: EULA gate, build resolution, verified jar cache, Paperclip preparation, an
 * offline localhost run directory with the plugins under test, launch and readiness. The EULA gate comes first, so
 * without the user's explicit acceptance nothing is requested, written or started.
 */
class PaperServerRunner(
    private val http: BoundedHttpClient = BoundedHttpClient(UrlPolicy.FILL),
    private val source: PaperBuildSource = FillApiClient(http),
    private val preparer: BundlerPreparer = BundlerPreparer(),
    private val launcher: ProcessLauncher = JvmProcessLauncher(),
    private val eulaWriter: (Path) -> Unit = EulaFile::write,
    private val runDirs: () -> Path = { RunDirectory.create() },
    private val sweep: () -> Unit = { RunDirectory.sweep() },
) {
    fun start(config: ServerRunConfig): ServerProcess {
        return start(config, forwarding = null)
    }

    /** Refuses what can be refused without a request, file or process. */
    internal fun check(config: ServerRunConfig) {
        if (!config.acceptEula) throw EulaNotAcceptedException()
        PluginInstaller.check(config.plugins)
    }

    /** [forwarding] non-null makes the server a backend of a proxy that holds the same secret. */
    internal fun start(config: ServerRunConfig, forwarding: ForwardingSecret?): ServerProcess {
        check(config)
        sweep()
        val cached = PaperJarCache(config.cacheRoot, http).obtain(source, config.version, config.build)
        JavaRequirement.check(cached.build, config.javaExecutable)
        val java = config.javaExecutable ?: JavaRequirement.currentJava()
        val bundlerDir = preparer.prepare(java, cached)
        val port = config.port ?: LoopbackPorts.free()
        val rcon = RconEndpoint.generate(LoopbackPorts.free(setOf(port)))
        val runDir = runDirs()
        try {
            if (config.keepRunDir) RunDirectory.markKept(runDir)
            ServerProperties.write(runDir, port, rcon, config.propertyOverrides)
            forwarding?.let { PaperForwarding.write(runDir, it) }
            PluginInstaller.install(config.plugins, runDir)
            PaperMetricsFile.write(runDir)
            eulaWriter(runDir)
            return ServerProcess.start(
                launcher, command(java, config, bundlerDir, cached), runDir, config.artifactDir, port, rcon,
                config.readyTimeout, config.stopTimeout, config.keepRunDir,
            )
        } catch (e: Throwable) {
            if (!config.keepRunDir) RunDirectory.deleteDespiteInterrupt(runDir)
            throw e
        }
    }

    private fun command(java: Path, config: ServerRunConfig, bundlerDir: Path, cached: CachedPaperJar): List<String> = listOf(
        java.toString(),
        "-Xmx${config.maxHeap}",
        "-Dfile.encoding=UTF-8",
        "-Dstdout.encoding=UTF-8",
        "-Dstderr.encoding=UTF-8",
        "-DbundlerRepoDir=$bundlerDir",
        "-jar",
        cached.jar.toString(),
        "--nogui",
    )
}
