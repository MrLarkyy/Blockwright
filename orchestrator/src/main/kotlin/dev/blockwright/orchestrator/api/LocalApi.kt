package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.ResolveRequest
import dev.blockwright.launcher.VersionResolver
import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.account.Accounts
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
 * first cuts a download still under way, then stops the clients and drops the download transport and the run directory of this process.
 */
object LocalApi {
    private const val RUN_PREFIX = "blockwright-run"

    fun start(options: LocalApiOptions): ApiServer {
        val policy = options.policy
        val cache = CacheLayout(options.cacheRoot)
        val transport = JdkHttpTransport(policy)
        val artifacts = options.runRoot?.let { Files.createTempDirectory(it, RUN_PREFIX) } ?: Files.createTempDirectory(RUN_PREFIX)
        val endpoint = AgentEndpoint()
        val accounts = options.accounts ?: DeferredAccounts { Accounts.forUser() }
        val spawner = ResolvingClientSpawner(
            resolve = { resolver(options, cache, transport).resolve(ResolveRequest(options.minecraftVersion)) },
            spawnerFor = { version ->
                LauncherClientSpawner(ClientLauncher(cache, Downloader(transport, policy)), endpoint, version, options.agentJar, artifacts, accounts::access)
            },
        )
        return try {
            ApiServer(
                options.config,
                spawner,
                endpoint,
                poolConfig = options.pool,
                accounts = accounts,
                beforePoolClose = {
                    spawner.close()
                    transport.abort()
                },
                onClose = { release(transport, artifacts) },
            )
        } catch (e: Throwable) {
            endpoint.close()
            release(transport, artifacts)
            throw e
        }
    }

    private fun resolver(options: LocalApiOptions, cache: CacheLayout, transport: JdkHttpTransport): VersionResolver =
        options.manifestUri?.let { VersionResolver(cache, transport, options.policy, manifestUri = it) }
            ?: VersionResolver(cache, transport, options.policy)

    @OptIn(ExperimentalPathApi::class)
    private fun release(transport: JdkHttpTransport, artifacts: Path) {
        try {
            transport.close()
        } finally {
            runCatching { artifacts.deleteRecursively() }
        }
    }
}
