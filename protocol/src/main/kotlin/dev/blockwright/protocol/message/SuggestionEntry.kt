package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

@Serializable
data class SuggestionEntry(val text: String, val tooltip: String? = null) {
    init {
        require(text.length <= MessageRules.MAX_SUGGESTION_TEXT) { "text must be at most ${MessageRules.MAX_SUGGESTION_TEXT} characters" }
        require(tooltip == null || tooltip.length <= MessageRules.MAX_SUGGESTION_TEXT) {
            "tooltip must be at most ${MessageRules.MAX_SUGGESTION_TEXT} characters"
        }
    }
}
