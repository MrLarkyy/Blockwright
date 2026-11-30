package dev.blockwright.launcher.launch

import dev.blockwright.protocol.LoopbackHosts
import java.net.URI
import java.util.UUID

/**
 * A signed-in Microsoft account for one client: the profile [uuid] and the access [token]. [servicesUrl] replaces the
 * Mojang services discovery host and exists as a test seam, so it must be an `http` URL on this machine.
 */
class OnlineAccess(val uuid: UUID, val token: Secret, val servicesUrl: String? = null) {
    init {
        if (servicesUrl != null) {
            val uri = runCatching { URI(servicesUrl) }.getOrNull()
            require(uri != null && uri.scheme == "http" && uri.userInfo == null && LoopbackHosts.isLoopback(uri.host)) {
                "servicesUrl must be an http URL on this machine"
            }
        }
    }

    override fun toString(): String = "OnlineAccess($uuid)"
}
