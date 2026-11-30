package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Turn the player's head towards the position. */
@Serializable
@SerialName("look_at")
data class LookAt(override val id: Long, val x: Double, val y: Double, val z: Double) : AgentRequest {
    init {
        MessageRules.coordinate("x", x)
        MessageRules.coordinate("y", y)
        MessageRules.coordinate("z", z)
    }
}
