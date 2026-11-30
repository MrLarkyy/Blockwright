package dev.blockwright.launcher.launch

import java.net.URI
import java.security.SecureRandom
import java.util.HexFormat

/**
 * Where the agent opens its control connection: a `ws` URL on this machine and the secret [token] it presents on the
 * upgrade. The URL goes to the client as a system property; the token only into its environment, never onto a command
 * line, into `client.args` or into a log ([toString] hides it).
 */
class ControlEndpoint(val url: URI, val token: String) {
    init {
        require(url.scheme == "ws") { "control url must use ws" }
        require(url.host in LOOPBACK_HOSTS) { "control url must point at this machine (127.0.0.1, ::1 or localhost)" }
        require(url.port in 1..MAX_PORT) { "control url needs a port" }
        require(url.userInfo == null && url.rawQuery == null && url.rawFragment == null) { "control url must not carry credentials, a query or a fragment" }
        require(TOKEN.matches(token)) { "control token must be $TOKEN_BYTES random bytes in lower-case hex" }
    }

    override fun toString(): String = "ControlEndpoint($url)"

    companion object {
        private const val TOKEN_BYTES = 16
        private const val MAX_PORT = 65535
        private val LOOPBACK_HOSTS = setOf("127.0.0.1", "[::1]", "localhost")
        private val TOKEN = Regex("[0-9a-f]{${TOKEN_BYTES * 2}}")
        private val random = SecureRandom()

        fun newToken(): String = HexFormat.of().formatHex(ByteArray(TOKEN_BYTES).also(random::nextBytes))
    }
}
