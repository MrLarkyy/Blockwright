package dev.blockwright.orchestrator.api.dto

import dev.blockwright.protocol.message.PlayerState
import kotlinx.serialization.Serializable

@Serializable
data class PlayerStateBody(
    val name: String,
    val uuid: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Double,
    val pitch: Double,
    val vx: Double,
    val vy: Double,
    val vz: Double,
    val onGround: Boolean,
    val health: Double,
    val food: Int,
    val gameMode: String,
    val dimension: String,
) {
    companion object {
        fun of(s: PlayerState) = PlayerStateBody(
            s.name, s.uuid, s.x, s.y, s.z, s.yaw, s.pitch, s.vx, s.vy, s.vz, s.onGround, s.health, s.food, s.gameMode, s.dimension,
        )
    }
}
