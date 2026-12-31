package dev.blockwright.agent.logic

import kotlin.math.floor

/** The chunk columns a body stands in. A body on a chunk border rests on blocks of more than one. */
object BodyChunks {
    private const val CHUNK_SHIFT = 4

    fun all(minX: Double, maxX: Double, minZ: Double, maxZ: Double, received: (x: Int, z: Int) -> Boolean): Boolean =
        columns(minX, maxX).all { x -> columns(minZ, maxZ).all { z -> received(x, z) } }

    private fun columns(min: Double, max: Double): IntRange =
        (floor(min).toInt() shr CHUNK_SHIFT)..(floor(max).toInt() shr CHUNK_SHIFT)
}
