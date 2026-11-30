package dev.blockwright.agent.control

import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.Hello
import net.fabricmc.loader.api.FabricLoader
import java.net.URI
import java.net.URISyntaxException

/** Builds the [ControlClient] from the launcher's `blockwright.control.url` and the token in the environment. */
object ControlSetup {
    private val LOOPBACK = setOf("127.0.0.1", "[::1]", "localhost")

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
        URI(url).takeIf { it.scheme == "ws" && it.host in LOOPBACK && it.port in 1..MAX_PORT && it.userInfo == null }
    } catch (_: URISyntaxException) {
        null
    }

    private fun hello(profile: String) = Hello(ProtocolVersion.CURRENT, version(AGENT_ID), version(MINECRAFT_ID), profile)

    private fun version(id: String): String =
        FabricLoader.getInstance().getModContainer(id).map { it.metadata.version.friendlyString }.orElse(UNKNOWN)

    private const val AGENT_ID = "blockwright-agent"
    private const val MINECRAFT_ID = "minecraft"
    private const val UNKNOWN = "unknown"
    private const val MAX_PORT = 65535
}
