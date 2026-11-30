package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The entities the client tracks within [radius] blocks, the player excluded. */
@Serializable
@SerialName("get_visible_entities")
data class GetVisibleEntities(override val id: Long, val radius: Int = DEFAULT_RADIUS) : AgentRequest {
    init {
        require(radius in 1..MAX_RADIUS) { "radius must be 1-$MAX_RADIUS" }
    }

    companion object {
        const val DEFAULT_RADIUS = 64
        private const val MAX_RADIUS = 128
    }
}
