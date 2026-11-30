package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("player_state")
data class PlayerState(
    override val id: Long,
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
) : AgentReply
