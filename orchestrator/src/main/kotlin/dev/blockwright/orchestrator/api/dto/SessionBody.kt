package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.Session
import kotlinx.serialization.Serializable

@Serializable
data class SessionBody(
    val id: String,
    val server: ServerBody,
    val username: String,
    val uuid: String,
    val identity: SessionIdentityBody,
    val profile: String,
    val resourcePackPolicy: String,
    val state: String,
    val createdAt: String,
    val client: String? = null,
    val endReason: String? = null,
    val endDetail: String? = null,
) {
    companion object {
        fun of(session: Session) = SessionBody(
            id = session.id,
            server = ServerBody(session.host, session.port),
            username = session.username,
            uuid = session.uuid.toString(),
            identity = SessionIdentityBody.of(session.identity),
            profile = session.profile,
            resourcePackPolicy = session.resourcePackPolicy.wire,
            state = session.state.wire,
            createdAt = session.createdAt.toString(),
            client = session.clientId,
            endReason = session.endReason?.wire,
            endDetail = session.endDetail,
        )
    }
}
