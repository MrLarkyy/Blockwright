package dev.blockwright.orchestrator.api

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat

/** The bearer secret of the HTTP API; never printed. */
class ApiToken private constructor(value: String) {
    private val expected = value.toByteArray(Charsets.UTF_8)

    /** Constant time in the contents; the length may leak, the token's length is public. */
    fun matches(presented: String): Boolean = MessageDigest.isEqual(presented.toByteArray(Charsets.UTF_8), expected)

    /** The secret, for the one place that hands it to the user. */
    fun reveal(): String = String(expected, Charsets.UTF_8)

    override fun toString(): String = "ApiToken(***)"

    companion object {
        const val MIN_LENGTH = 32
        private const val RANDOM_BYTES = 16
        private val ALLOWED = Regex("[A-Za-z0-9_-]+")
        private val random = SecureRandom()

        fun generate(): ApiToken = ApiToken(HexFormat.of().formatHex(ByteArray(RANDOM_BYTES).also(random::nextBytes)))

        fun of(value: String): ApiToken {
            require(value.length >= MIN_LENGTH) { "an API token needs at least $MIN_LENGTH characters" }
            require(ALLOWED.matches(value)) { "an API token may only contain letters, digits, '_' and '-'" }
            return ApiToken(value)
        }
    }
}
