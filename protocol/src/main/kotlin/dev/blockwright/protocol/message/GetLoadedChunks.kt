package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("get_loaded_chunks")
data class GetLoadedChunks(override val id: Long) : AgentRequest
