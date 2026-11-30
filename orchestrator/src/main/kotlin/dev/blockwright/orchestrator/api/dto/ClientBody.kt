package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.ClientInfo
import kotlinx.serialization.Serializable

@Serializable
data class ClientBody(val id: String, val health: String, val session: String? = null, val pid: Long? = null) {
    companion object {
        fun of(client: ClientInfo) = ClientBody(client.id, client.health.wire, client.session, client.pid)
    }
}
