package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.session.SessionAction
import kotlinx.serialization.Serializable

@Serializable
data class SuggestBody(val text: String) {
    fun toAction() = SessionAction.Suggest(text)
}
