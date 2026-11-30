package dev.blockwright.orchestrator.api

import dev.blockwright.protocol.LoopbackHosts

/** Where and how the HTTP API listens; loopback unless [allowNonLoopback] says otherwise. */
data class ApiConfig(
    val host: String = DEFAULT_HOST,
    val port: Int = 0,
    val token: ApiToken = ApiToken.generate(),
    val allowNonLoopback: Boolean = false,
    val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES,
) {
    init {
        require(port in 0..MAX_PORT) { "port must be 0..$MAX_PORT" }
        require(maxBodyBytes > 0) { "maxBodyBytes must be positive" }
        require(allowNonLoopback || LoopbackHosts.isLoopback(host)) {
            "the API binds to this machine only; '$host' needs allowNonLoopback"
        }
    }

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_MAX_BODY_BYTES = 65536
        private const val MAX_PORT = 65535
    }
}
