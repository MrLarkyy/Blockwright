package dev.blockwright.launcher.launch

import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.download.Downloader
import dev.blockwright.launcher.launch.fabric.FabricRuntime
import dev.blockwright.launcher.platform.Platform
import dev.blockwright.launcher.platform.RuleEvaluator
import dev.blockwright.protocol.AgentProperties
import java.nio.file.Files
import java.nio.file.Path

/**
 * Starts resolved clients with Fabric and the Blockwright agent. Everything that can be refused is checked before
 * a file is written or a process starts: the username, the agent jar's Minecraft version, legacy natives (no client
 * is given them) and the JVM version. Each client gets a throwaway run directory with a generated `options.txt`, an
 * empty assets directory and an empty directory to unpack its natives into; run directories left by an owner killed without hooks are removed first.
 */
class ClientLauncher(
    private val cache: CacheLayout,
    private val downloader: Downloader,
    private val starter: ClientProcessStarter = ClientProcessStarter.JVM,
    private val fabric: () -> FabricRuntime = FabricRuntime::pinned,
    platform: Platform = Platform.current(),
) {
    private val arguments = ClientArguments(RuleEvaluator(platform))

    /**
     * Downloads the pinned Fabric runtime into the cache now, so a timed [launch] only verifies it; returns its
     * classpath entries. [launch] does the same on its own when this was never called.
     */
    fun prepare(): List<Path> = fabric().ensure(downloader, cache)

    private fun environment(config: ClientLaunchConfig): Map<String, String> = buildMap {
        config.control?.let { put(AgentProperties.CONTROL_TOKEN_ENV, it.token) }
        config.online?.let { put(AgentProperties.ACCESS_TOKEN_ENV, it.token.reveal()) }
    }

    fun launch(config: ClientLaunchConfig): ClientProcess {
        OfflineUuid.validate(config.username)
        if (config.online != null && config.keepRunDir) throw LaunchException("a client with a Microsoft account cannot keep its run directory")
        AgentJar.read(config.agentJar).requireMinecraft(config.version.id)
        if (config.version.legacyNatives) throw LaunchException("version ${config.version.id} needs legacy natives, which this launcher does not give a client")
        val java = config.javaExecutable?.let(JavaRuntime::of) ?: JavaRuntime.current()
        java.requireAtLeast(config.version.javaMajor)
        // Real paths: Fabric tells its own loader jars from game jars by comparing their locations, so a cache
        // reached through a symbolic link would otherwise load the loader a second time inside the game.
        val classpath = (prepare() + config.version.classpath).map { it.toRealPath() }

        RunDirectory.sweep()
        val runDir = RunDirectory.create()
        try {
            val gameDir = runDir.resolve(ClientProcess.GAME_DIR)
            val assetsDir = Files.createDirectories(runDir.resolve("assets"))
            val nativesDir = Files.createDirectories(runDir.resolve("natives"))
            GameOptionsFile.write(gameDir)
            val token = AgentStatusLine.newToken()
            val inputs = ClientArguments.Inputs(config, classpath, gameDir, nativesDir, assetsDir, cache.root.resolve("libraries"), ProcessHandle.current().pid(), token)
            val command = LaunchCommand.write(java.executable, runDir.resolve("client.args"), arguments.build(inputs))
            return ClientProcess.start(starter, command, runDir, config.artifactDir, config.stopTimeout, config.keepRunDir, token, environment(config))
        } catch (e: Throwable) {
            RunDirectory.delete(runDir)
            throw e
        }
    }
}
