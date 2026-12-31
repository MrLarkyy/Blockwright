package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.orchestrator.pool.PoolConfig
import java.net.URI
import java.nio.file.Path

/**
 * What [LocalApi] needs to run real clients: the agent jar, the client version and where downloads are cached.
 * [runRoot] is where the per-process run directory is made (the system temp directory by default); [policy] and
 * [manifestUri] only change where and how downloads are fetched. [accounts] backs `microsoft` identities; null uses
 * the stored accounts of this user, looked at only when a session asks for one.
 */
data class LocalApiOptions(
    val agentJar: Path,
    val minecraftVersion: String,
    val cacheRoot: Path = CacheLayout.defaultRoot(),
    val config: ApiConfig = ApiConfig(),
    val runRoot: Path? = null,
    val policy: DownloadPolicy = DownloadPolicy(),
    val manifestUri: URI? = null,
    val accounts: AccountSource? = null,
    val pool: PoolConfig = PoolConfig(),
)
