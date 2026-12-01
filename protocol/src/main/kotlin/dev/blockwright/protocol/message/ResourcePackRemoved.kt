package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The server popped pack [id], or every pack when [id] is absent. */
@Serializable
@SerialName("resource_pack_removed")
data class ResourcePackRemoved(val id: String? = null) : AgentEvent {
    init {
        if (id != null) MessageRules.packId("id", id)
    }
}
