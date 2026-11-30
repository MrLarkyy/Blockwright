package dev.blockwright.orchestrator.api.dto

import dev.blockwright.protocol.message.ChunkCoord
import kotlinx.serialization.Serializable

@Serializable
data class ChunksBody(val chunks: List<ChunkCoord>)
