package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class ChatBody(val message: String) {
    fun toAction() = SessionAction.Chat(message)
}
