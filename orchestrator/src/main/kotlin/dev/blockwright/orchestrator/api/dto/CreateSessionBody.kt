package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionRequest
import kotlinx.serialization.Serializable

@Serializable
data class CreateSessionBody(
    val server: ServerBody,
    val username: String? = null,
    val profile: String? = null,
    val identity: IdentityBody? = null,
    val resourcePackPolicy: String? = null,
) {
    fun toRequest(): SessionRequest {
        require(username == null || identity == null) { "give either username or identity, not both" }
        return SessionRequest(server.host, server.port, username, profile, identity?.toRequest(), resourcePackPolicy)
    }
}
