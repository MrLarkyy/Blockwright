package dev.blockwright.orchestrator.api.dto

import dev.blockwright.protocol.message.SuggestionEntry
import dev.blockwright.protocol.message.Suggestions
import kotlinx.serialization.Serializable

@Serializable
data class SuggestionsBody(val start: Int, val length: Int, val suggestions: List<SuggestionEntry>, val truncated: Boolean) {
    companion object {
        fun of(reply: Suggestions) = SuggestionsBody(reply.start, reply.length, reply.suggestions, reply.truncated)
    }
}
