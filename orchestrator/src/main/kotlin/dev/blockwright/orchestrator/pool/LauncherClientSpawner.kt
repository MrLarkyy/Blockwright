package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.ResolvedVersion
import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.launch.ClientLaunchConfig
import dev.blockwright.launcher.launch.ClientLauncher
import dev.blockwright.launcher.launch.ClientProcess
import dev.blockwright.launcher.launch.OnlineAccess
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.session.ScreenshotFiles
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

/**
 * Starts real clients with [launcher]; each gets its own token on [endpoint] and its run files under [ArtifactLayout.dir] of [artifactRoot],
 * unique per spawner so runs sharing a root never overwrite each other. A request with an account signs in through
 * [accessFor] on the spawning thread; an [AccountException] there ends the start and nothing else is started.
 */
class LauncherClientSpawner(
    private val launcher: ClientLauncher,
    private val endpoint: AgentEndpoint,
    private val version: ResolvedVersion,
    private val agentJar: Path,
    private val artifactRoot: Path,
    private val accessFor: ((String) -> OnlineAccess)? = null,
) : ClientSpawner {
    private val layout = ArtifactLayout(artifactRoot)

    override fun spawn(id: String, request: SpawnRequest, onLink: (AgentLink) -> Unit): PooledClient {
        val online = request.account?.let { ref ->
            (accessFor ?: throw AccountException("no Microsoft account is available"))(ref)
        }
        val (control, link) = endpoint.expect()
        link.thenAccept(onLink)
        val process = try {
            launcher.launch(
                ClientLaunchConfig(
                    version = version,
                    agentJar = agentJar,
                    profile = request.profile,
                    serverHost = request.host,
                    serverPort = request.port,
                    username = request.username,
                    artifactDir = layout.dir(id),
                    control = control,
                    online = online,
                    resourcePackPolicy = request.resourcePackPolicy,
                ),
            )
        } catch (e: Exception) {
            link.completeExceptionally(e)
            throw e
        }
        return ProcessClient(process, link)
    }

    private class ProcessClient(private val process: ClientProcess, override val link: CompletableFuture<AgentLink>) : PooledClient {
        override val pid: Long = process.pid
        override val screenshotDir: Path = process.runDir.resolve(ClientProcess.GAME_DIR).resolve(ScreenshotFiles.DIRECTORY)
        override val exited: CompletableFuture<Int?> = process.onExit()

        override fun keepLog(target: Path): Boolean {
            process.keepLog(target)
            return true
        }

        override fun stop() {
            process.stop()
        }
    }
}
