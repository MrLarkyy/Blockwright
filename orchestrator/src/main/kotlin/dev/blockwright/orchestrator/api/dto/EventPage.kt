package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.ApiEvent
import kotlinx.serialization.Serializable

@Serializable
data class EventPage(val events: List<ApiEvent>)
