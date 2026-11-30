package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.ResolveRequest
import dev.blockwright.launcher.VersionResolver
import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.Downloader
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.ClientLauncher
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.pool.ResolvingClientSpawner
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

/**
 * The HTTP API wired to real clients. Nothing touches the network until the first session starts; closing the server
 * stops the clients, then drops the download transport and the run directory of this process.
 */
object LocalApi {
    fun start(options: LocalApiOptions): ApiServer {
        val policy = DownloadPolicy()
        val cache = CacheLayout(options.cacheRoot)
        val transport = JdkHttpTransport(policy)
        val artifacts = Files.createTempDirectory("blockwright-run")
        val endpoint = AgentEndpoint()
        val spawner = ResolvingClientSpawner(
            resolve = { VersionResolver(cache, transport, policy).resolve(ResolveRequest(options.minecraftVersion)) },
            spawnerFor = { version ->
                LauncherClientSpawner(ClientLauncher(cache, Downloader(transport, policy)), endpoint, version, options.agentJar, artifacts)
            },
        )
        return try {
            ApiServer(options.config, spawner, endpoint, onClose = { release(transport, artifacts) })
        } catch (e: Throwable) {
            endpoint.close()
            release(transport, artifacts)
            throw e
        }
    }

    @OptIn(ExperimentalPathApi::class)
    private fun release(transport: JdkHttpTransport, artifacts: Path) {
        try {
            transport.close()
        } finally {
            runCatching { artifacts.deleteRecursively() }
        }
    }
}
