package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionRequest
import kotlinx.serialization.Serializable

@Serializable
data class CreateSessionBody(val server: ServerBody, val username: String? = null, val profile: String? = null) {
    fun toRequest() = SessionRequest(server.host, server.port, username, profile)
}
