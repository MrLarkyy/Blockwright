package dev.blockwright.launcher.launch

import dev.blockwright.launcher.ResolvedVersion
import dev.blockwright.protocol.ResourcePackPolicy
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * One client launch. Typed fields only: no free-form JVM or game arguments reach the command line. The client joins
 * [serverHost]:[serverPort] as the offline player [username]; its console and Minecraft log end up in [artifactDir].
 * [javaExecutable] null runs the launcher's own JVM. With [online] the client signs in as that Microsoft account
 * instead and [username] must be its profile name. [resourcePackPolicy] is how the client answers every resource pack.
 */
data class ClientLaunchConfig(
    val version: ResolvedVersion,
    val agentJar: Path,
    val profile: LaunchProfile,
    val serverHost: String,
    val serverPort: Int,
    val username: String,
    val artifactDir: Path,
    val javaExecutable: Path? = null,
    val trace: TraceRequest? = null,
    val control: ControlEndpoint? = null,
    val stopTimeout: Duration = 30.seconds,
    val keepRunDir: Boolean = false,
    val online: OnlineAccess? = null,
    val resourcePackPolicy: ResourcePackPolicy = ResourcePackPolicy.ACCEPT,
) {
    init {
        require(serverPort in 1..MAX_PORT) { "serverPort must be 1-$MAX_PORT" }
        require(isValidHost(serverHost)) { "serverHost must be a host name or IP address" }
        require(stopTimeout.isPositive()) { "stopTimeout must be positive" }
    }

    companion object {
        private const val MAX_PORT = 65535
        private val HOST = Regex("[A-Za-z0-9.:\\-\\[\\]]{1,253}")

        /** The rule [serverHost] must satisfy, for callers that validate before launching. */
        fun isValidHost(host: String): Boolean = HOST.matches(host)
    }
}
