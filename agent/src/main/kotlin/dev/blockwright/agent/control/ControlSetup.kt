package dev.blockwright.agent.control

import dev.blockwright.protocol.LoopbackHosts
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.Hello
import net.fabricmc.loader.api.FabricLoader
import java.net.URI
import java.net.URISyntaxException

/** Builds the [ControlClient] from the launcher's `blockwright.control.url` and the token in the environment. */
object ControlSetup {
    /** Null without a url (no control: the client runs as it always did) or with one that cannot be trusted. */
    fun create(
        url: String?,
        token: String?,
        profile: String,
        game: Lazy<GameControl>,
        shutdown: (String) -> Unit,
        report: (String) -> Unit,
    ): ControlClient? {
        if (url.isNullOrBlank()) return null
        val uri = parse(url)
        if (uri == null || token.isNullOrBlank()) {
            report("control url or token missing or not a loopback ws url")
            shutdown("control-refused")
            return null
        }
        return ControlClient(uri, token, hello(profile), game, shutdown, report)
    }

    internal fun parse(url: String): URI? = try {
        URI(url).takeIf(LoopbackHosts::isControlUrl)
    } catch (_: URISyntaxException) {
        null
    }

    private fun hello(profile: String) = Hello(ProtocolVersion.CURRENT, version(AGENT_ID), version(MINECRAFT_ID), profile)

    private fun version(id: String): String =
        FabricLoader.getInstance().getModContainer(id).map { it.metadata.version.friendlyString }.orElse(UNKNOWN)

    private const val AGENT_ID = "blockwright-agent"
    private const val MINECRAFT_ID = "minecraft"
    private const val UNKNOWN = "unknown"
}
