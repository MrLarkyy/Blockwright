package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.cache.CacheLayout
import java.nio.file.Path

/** What [LocalApi] needs to run real clients: the agent jar, the client version and where downloads are cached. */
data class LocalApiOptions(
    val agentJar: Path,
    val minecraftVersion: String,
    val cacheRoot: Path = CacheLayout.defaultRoot(),
    val config: ApiConfig = ApiConfig(),
)
