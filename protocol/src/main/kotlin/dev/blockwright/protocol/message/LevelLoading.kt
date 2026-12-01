package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The client starts waiting for a new level because of [trigger]. [dimension] is the level it enters,
 * [previousDimension] the one it leaves (a respawn only), [dead] whether the player was dead when the packet arrived.
 */
@Serializable
@SerialName("level_loading")
data class LevelLoading(
    val trigger: LevelTrigger,
    val dimension: String,
    val previousDimension: String? = null,
    val dead: Boolean = false,
) : AgentEvent {
    init {
        MessageRules.dimensionId("dimension", dimension)
        if (previousDimension != null) MessageRules.dimensionId("previousDimension", previousDimension)
    }
}
