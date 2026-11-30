package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Completions for the [Suggest] with the same [id]; [start] and [length] mark the replaced span of the text; [truncated] when more than 128 existed. */
@Serializable
@SerialName("suggestions")
data class Suggestions(
    override val id: Long,
    val start: Int,
    val length: Int,
    val suggestions: List<SuggestionEntry>,
    val truncated: Boolean = false,
) : AgentReply {
    init {
        require(start >= 0 && length >= 0) { "start and length must not be negative" }
        require(suggestions.size <= MessageRules.MAX_SUGGESTIONS) { "suggestions must have at most ${MessageRules.MAX_SUGGESTIONS} entries" }
    }
}
