package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("get_player_state")
data class GetPlayerState(override val id: Long) : AgentRequest
