package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class CommandBody(val command: String, val feedbackTicks: Int? = null) {
    fun toAction() = SessionAction.Command(command, feedbackTicks)
}
