package dev.blockwright.orchestrator.session

/**
 * What a caller asks of [SessionService.create]; [profile] defaults to `logic` and [resourcePackPolicy] to `accept`. The identity is [identity], or
 * [username] as a fixed offline name (not both); with neither the session gets a generated offline name.
 */
data class SessionRequest(
    val host: String,
    val port: Int,
    val username: String? = null,
    val profile: String? = null,
    val identity: IdentityRequest? = null,
    val resourcePackPolicy: String? = null,
)
