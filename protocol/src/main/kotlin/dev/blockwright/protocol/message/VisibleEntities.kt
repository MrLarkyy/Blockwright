package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("visible_entities")
data class VisibleEntities(override val id: Long, val entities: List<EntityInfo>) : AgentReply
