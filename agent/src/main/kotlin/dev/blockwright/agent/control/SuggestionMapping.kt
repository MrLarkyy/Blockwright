package dev.blockwright.agent.control

import com.mojang.brigadier.suggestion.Suggestions as BrigadierSuggestions
import dev.blockwright.protocol.message.SuggestionEntry
import dev.blockwright.protocol.message.Suggestions

/** Brigadier's completions as the protocol's capped list: 128 entries, texts cut to 128 characters. */
object SuggestionMapping {
    const val MAX_ENTRIES = 128
    const val MAX_TEXT = 128

    fun toMessage(id: Long, suggestions: BrigadierSuggestions): Suggestions {
        val range = suggestions.range
        val entries = suggestions.list.take(MAX_ENTRIES).map {
            SuggestionEntry(ControlText.cap(it.text, MAX_TEXT), it.tooltip?.string?.let { tip -> ControlText.cap(tip, MAX_TEXT) })
        }
        return Suggestions(id, range.start, range.length, entries, suggestions.list.size > MAX_ENTRIES)
    }
}
