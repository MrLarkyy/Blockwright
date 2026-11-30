package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class CommandBody(val command: String) {
    fun toAction() = SessionAction.Command(command)
}
