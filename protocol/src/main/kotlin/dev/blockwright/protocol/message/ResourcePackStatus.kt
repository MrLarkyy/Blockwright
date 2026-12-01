package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The client answered pack [id] with [status]; [reason] explains a `failed_download` (`[a-z0-9_]`, at most 64). */
@Serializable
@SerialName("resource_pack_status")
data class ResourcePackStatus(val id: String, val status: PackStatus, val reason: String? = null) : AgentEvent {
    init {
        MessageRules.packId("id", id)
        if (reason != null) MessageRules.packReason("reason", reason)
    }
}
