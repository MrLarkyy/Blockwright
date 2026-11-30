package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** A chunk position (block coordinate shifted right by 4). */
@Serializable
data class ChunkCoord(val x: Int, val z: Int)
