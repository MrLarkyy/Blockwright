package dev.blockwright.serverrunner

import java.security.SecureRandom
import java.util.HexFormat

/** The loopback RCON port and the random password the runner configures; the password is never rendered. */
class RconEndpoint(val port: Int, private val password: String) {
    internal fun password(): String = password

    override fun toString(): String = "RconEndpoint(port=$port)"

    companion object {
        private val RANDOM = SecureRandom()
        private const val PASSWORD_BYTES = 16

        fun generate(port: Int): RconEndpoint {
            val bytes = ByteArray(PASSWORD_BYTES).also(RANDOM::nextBytes)
            return RconEndpoint(port, HexFormat.of().formatHex(bytes))
        }
    }
}
