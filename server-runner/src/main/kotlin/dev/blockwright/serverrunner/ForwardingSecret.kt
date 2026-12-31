package dev.blockwright.serverrunner

import java.security.SecureRandom
import java.util.HexFormat

/** The random secret a proxy and its backends share for one network start; it is never rendered. */
internal class ForwardingSecret(private val value: String) {
    fun value(): String = value

    override fun toString(): String = "ForwardingSecret(***)"

    companion object {
        private val RANDOM = SecureRandom()
        private const val SECRET_BYTES = 16

        fun generate(): ForwardingSecret {
            val bytes = ByteArray(SECRET_BYTES).also(RANDOM::nextBytes)
            return ForwardingSecret(HexFormat.of().formatHex(bytes))
        }
    }
}
