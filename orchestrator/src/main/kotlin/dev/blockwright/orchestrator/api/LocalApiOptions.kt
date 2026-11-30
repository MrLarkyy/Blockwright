package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.download.DownloadPolicy
import java.net.URI
import java.nio.file.Path

/**
 * What [LocalApi] needs to run real clients: the agent jar, the client version and where downloads are cached.
 * [runRoot] is where the per-process run directory is made (the system temp directory by default); [policy] and
 * [manifestUri] only change where and how downloads are fetched.
 */
data class LocalApiOptions(
    val agentJar: Path,
    val minecraftVersion: String,
    val cacheRoot: Path = CacheLayout.defaultRoot(),
    val config: ApiConfig = ApiConfig(),
    val runRoot: Path? = null,
    val policy: DownloadPolicy = DownloadPolicy(),
    val manifestUri: URI? = null,
)
