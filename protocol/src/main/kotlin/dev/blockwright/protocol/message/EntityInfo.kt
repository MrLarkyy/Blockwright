package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** [id] is the client's entity id, [type] the entity type key such as `minecraft:zombie`. */
@Serializable
data class EntityInfo(val id: Int, val type: String, val uuid: String, val name: String, val x: Double, val y: Double, val z: Double)
