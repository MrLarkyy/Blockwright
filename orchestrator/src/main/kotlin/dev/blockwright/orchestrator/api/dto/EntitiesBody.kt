package dev.blockwright.orchestrator.api.dto

import dev.blockwright.protocol.message.EntityInfo
import kotlinx.serialization.Serializable

@Serializable
data class EntitiesBody(val entities: List<EntityInfo>)
