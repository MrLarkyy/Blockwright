package dev.blockwright.serverrunner

import dev.blockwright.serverrunner.fill.FillApiClient
import java.nio.file.Path

/**
 * Starts throwaway test networks: the backends as [PaperServerRunner] servers, then a Velocity proxy in front of them
 * with modern forwarding and a secret generated for this start. Every backend's EULA gate and the proxy's plugins are
 * checked before anything is requested, written or started; a failed start leaves nothing running.
 */
class VelocityNetworkRunner(
    private val http: BoundedHttpClient = BoundedHttpClient(UrlPolicy.FILL),
    private val backendRunner: PaperServerRunner = PaperServerRunner(http),
    private val source: PaperBuildSource = FillApiClient(http, FillProject.VELOCITY.baseUri, project = FillProject.VELOCITY),
    private val launcher: ProcessLauncher = JvmProcessLauncher(),
    private val runDirs: () -> Path = { RunDirectory.create("blockwright-velocity-") },
) {
    fun start(config: NetworkRunConfig): ServerNetwork {
        config.backends.forEach { backendRunner.check(it.server) }
        PluginInstaller.check(config.proxy.plugins, PluginInstaller.VELOCITY_DESCRIPTORS, FillProject.VELOCITY.displayName)
        // Before any backend runs: a proxy that cannot be had fails the start without them.
        val proxyJar = obtainProxy(config.proxy)
        val secret = ForwardingSecret.generate()
        val backends = LinkedHashMap<String, ServerProcess>()
        try {
            config.backends.forEach { backends[it.name] = backendRunner.start(it.server, secret) }
            val proxy = startProxy(config.proxy, proxyJar, secret, backends.map { (name, server) -> name to server.port })
            return ServerNetwork(proxy, backends)
        } catch (e: Throwable) {
            // The wait that threw consumed the interrupt; restored, the members below are killed without a grace wait.
            if (e is InterruptedException) Thread.currentThread().interrupt()
            runCatching { ServerNetwork.stopAll(backends.values.reversed().map { it::stop }) }.onFailure(e::addSuppressed)
            throw e
        }
    }

    private fun obtainProxy(config: ProxyRunConfig): CachedPaperJar {
        val cached = PaperJarCache(config.cacheRoot, http, project = FillProject.VELOCITY).obtain(source, config.version, config.build)
        JavaRequirement.check(cached.build, config.javaExecutable, project = FillProject.VELOCITY)
        return cached
    }

    private fun startProxy(
        config: ProxyRunConfig,
        cached: CachedPaperJar,
        secret: ForwardingSecret,
        backends: List<Pair<String, Int>>,
    ): VelocityProxy {
        val java = config.javaExecutable ?: JavaRequirement.currentJava()
        val port = config.port ?: LoopbackPorts.free(backends.map { it.second }.toSet())
        val runDir = runDirs()
        try {
            if (config.keepRunDir) RunDirectory.markKept(runDir)
            VelocityConfig.write(runDir, port, secret, backends)
            PluginInstaller.install(config.plugins, runDir, PluginInstaller.VELOCITY_DESCRIPTORS, FillProject.VELOCITY.displayName)
            return VelocityProxy.start(
                launcher, command(java, config, cached), runDir, config.artifactDir, port,
                config.readyTimeout, config.stopTimeout, config.keepRunDir,
            )
        } catch (e: Throwable) {
            if (!config.keepRunDir) RunDirectory.deleteDespiteInterrupt(runDir)
            throw e
        }
    }

    private fun command(java: Path, config: ProxyRunConfig, cached: CachedPaperJar): List<String> = listOf(
        java.toString(),
        "-Xmx${config.maxHeap}",
        "-Dfile.encoding=UTF-8",
        "-Dstdout.encoding=UTF-8",
        "-Dstderr.encoding=UTF-8",
        "-jar",
        cached.jar.toString(),
    )
}
