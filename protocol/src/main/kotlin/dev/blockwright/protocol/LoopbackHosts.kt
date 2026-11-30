package dev.blockwright.protocol

import java.net.URI

/** The one rule for where a control url may point: this machine, no credentials, a port. */
object LoopbackHosts {
    private val HOSTS = setOf("127.0.0.1", "[::1]", "localhost")
    private const val MAX_PORT = 65535

    fun isLoopback(host: String?): Boolean = host in HOSTS

    fun isControlUrl(url: URI): Boolean =
        url.scheme == "ws" && isLoopback(url.host) && url.port in 1..MAX_PORT && url.userInfo == null
}
