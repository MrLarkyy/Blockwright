package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("loaded_chunks")
data class LoadedChunks(override val id: Long, val chunks: List<ChunkCoord>) : AgentReply
