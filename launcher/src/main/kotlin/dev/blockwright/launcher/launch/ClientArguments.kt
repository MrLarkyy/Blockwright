package dev.blockwright.launcher.launch

import dev.blockwright.launcher.launch.fabric.FabricRuntime
import dev.blockwright.launcher.platform.RuleEvaluator
import dev.blockwright.protocol.AgentProperties
import java.io.File
import java.nio.file.Path

/**
 * The full argument list after `java`: profile flags and Blockwright properties, the version's JVM arguments (with
 * the classpath), Fabric's Knot main class, then the version's game arguments with quick play to the server.
 * Mojang services point at an unreachable loopback URL and the access token is the non-secret `0`, so an offline
 * client never talks to Mojang with a fake identity. An online client keeps `0` in the arguments too: a command line
 * is readable by other processes, so its token travels in the environment (see [ClientLauncher]).
 */
class ClientArguments(private val rules: RuleEvaluator) {
    /**
     * [classpath] is the Fabric runtime followed by the version's classpath (client jar last); [statusToken] is the
     * launch's secret the agent writes into each status line. [nativesDir] belongs to this client alone: the game
     * unpacks libraries into it without locking, so a directory shared by clients lets one load a half-written file.
     */
    data class Inputs(
        val config: ClientLaunchConfig,
        val classpath: List<Path>,
        val gameDir: Path,
        val nativesDir: Path,
        val assetsDir: Path,
        val librariesDir: Path,
        val parentPid: Long,
        val statusToken: String,
    )

    fun build(inputs: Inputs): List<String> {
        val config = inputs.config
        val version = config.version
        OfflineUuid.validate(config.username)
        val online = config.online
        val uuid = online?.uuid ?: OfflineUuid.of(config.username)
        val classpath = inputs.classpath.joinToString(File.pathSeparator) { it.toString() }
        val values = mapOf(
            "natives_directory" to inputs.nativesDir.toString(),
            "launcher_name" to LAUNCHER_NAME,
            "launcher_version" to LAUNCHER_VERSION,
            "classpath" to classpath,
            "classpath_separator" to File.pathSeparator,
            "library_directory" to inputs.librariesDir.toString(),
            "auth_player_name" to config.username,
            "version_name" to version.id,
            "game_directory" to inputs.gameDir.toString(),
            "assets_root" to inputs.assetsDir.toString(),
            "assets_index_name" to (version.assetIndexId ?: version.details.assetIndex?.id ?: version.id),
            "auth_uuid" to OfflineUuid.undashed(uuid),
            "auth_access_token" to OFFLINE_TOKEN,
            "clientid" to OFFLINE_TOKEN,
            "auth_xuid" to OFFLINE_TOKEN,
            "user_type" to if (online != null) "msa" else "legacy",
            "version_type" to LAUNCHER_NAME,
            "quickPlayMultiplayer" to "${config.serverHost}:${config.serverPort}",
        )
        val template = ArgumentTemplate(rules)
        return buildList {
            addAll(config.profile.jvmFlags)
            add("-D${AgentProperties.PROFILE}=${config.profile.agentProfile}")
            add("-D${AgentProperties.PARENT_PID}=${inputs.parentPid}")
            add("-D${AgentProperties.STATUS_TOKEN}=${inputs.statusToken}")
            add("-D$FABRIC_ADD_MODS=${config.agentJar.toAbsolutePath()}")
            add("-D${AgentProperties.IDENTITY}=${if (online != null) "microsoft" else "offline"}")
            add("-D${AgentProperties.RESOURCE_PACK_POLICY}=${config.resourcePackPolicy.wire}")
            discoveryHost(online)?.let { add("-D$DISCOVERY_PROPERTY=$it") }
            config.control?.let { add("-D${AgentProperties.CONTROL_URL}=${it.url}") }
            config.trace?.let {
                add("-D${AgentProperties.TRACE_OUT}=${it.output.toAbsolutePath()}")
                add("-D${AgentProperties.TRACE_SCRIPT}=${it.script}")
            }
            addAll(template.expand(version.details, ArgumentTemplate.Section.JVM, values, FEATURES))
            add(FabricRuntime.MAIN_CLASS)
            addAll(template.expand(version.details, ArgumentTemplate.Section.GAME, values, FEATURES))
            addAll(listOf("--graphicsBackend", "opengl"))
        }
    }

    /** Offline: unreachable, so no fake identity talks to Mojang. Online: Mojang's own services, unless a test seam says otherwise. */
    private fun discoveryHost(online: OnlineAccess?): String? = if (online == null) UNREACHABLE_SERVICES else online.servicesUrl

    companion object {
        const val LAUNCHER_NAME = "blockwright"
        const val LAUNCHER_VERSION = "0.1.0"
        const val OFFLINE_TOKEN = "0"
        const val FABRIC_ADD_MODS = "fabric.addMods"
        const val DISCOVERY_PROPERTY = "minecraft.api.discovery.host"

        /** Port 9 (discard) on loopback: connections are refused at once, nothing leaves the machine. */
        const val UNREACHABLE_SERVICES = "http://127.0.0.1:9/minecraft/client"

        /** Only quick play to a server; never demo mode, custom resolution or a quick-play log file. */
        val FEATURES = mapOf("is_quick_play_multiplayer" to true)
    }
}
