package dev.blockwright.orchestrator.api.dto

import kotlinx.serialization.Serializable

/** Both fields are absent while no screen is open. */
@Serializable
data class ScreenBody(val screen: String? = null, val title: String? = null)
