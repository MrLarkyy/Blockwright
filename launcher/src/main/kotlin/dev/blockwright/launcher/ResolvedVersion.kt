package dev.blockwright.launcher

import dev.blockwright.launcher.manifest.VersionDetails
import java.nio.file.Path

/**
 * A version whose files all sit verified in the cache. [classpath] follows the version JSON order and ends with
 * [clientJar]; [nativesDir] always exists. [assetsDir] and [assetIndexId] are set only when assets were requested.
 * The raw launch arguments stay in [details] (`arguments` or `minecraftArguments`).
 *
 * [nativesDir] holds the extracted legacy natives of the version and is shared by everyone resolving it. A client is
 * not given this directory to write into: it unpacks into one of its own. A cache used before may still hold files
 * a game wrote here; they stay across resolves. A version with [legacyNatives] can therefore not be launched.
 */
data class ResolvedVersion(
    val id: String,
    val mainClass: String,
    val clientJar: Path,
    val classpath: List<Path>,
    val nativesDir: Path,
    val assetsDir: Path?,
    val assetIndexId: String?,
    val javaMajor: Int?,
    val details: VersionDetails,
    val legacyNatives: Boolean = false,
)
