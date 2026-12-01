package dev.blockwright.protocol.message

import java.util.UUID

internal object MessageRules {
    const val MAX_TEXT = 256
    const val MAX_FEEDBACK_TEXT = 256
    const val MAX_FEEDBACK_LINES = 32
    const val MAX_SUGGESTION_TEXT = 128
    const val MAX_SUGGESTIONS = 128
    const val MAX_PACK_HASH = 64
    const val MAX_PACK_REASON = 64
    const val MAX_DIMENSION_ID = 128
    const val MAX_COORDINATE = 30_000_000.0

    fun coordinate(name: String, value: Double) {
        require(value.isFinite() && value in -MAX_COORDINATE..MAX_COORDINATE) { "$name must be a finite coordinate within ±30000000" }
    }

    /** A chat line or a command: 1-256 characters, no control characters, no leading slash (commands are sent without it). */
    fun text(name: String, value: String) {
        require(value.length in 1..MAX_TEXT) { "$name must be 1-$MAX_TEXT characters" }
        noControlOrSlash(name, value)
    }

    /** Like [text] but may be empty: the start of a command to complete. */
    fun prefix(name: String, value: String) {
        require(value.length <= MAX_TEXT) { "$name must be at most $MAX_TEXT characters" }
        noControlOrSlash(name, value)
    }

    /** Text received from the server: any content up to the cap (it may hold line breaks). */
    fun feedbackText(name: String, value: String) {
        require(value.length <= MAX_FEEDBACK_TEXT) { "$name must be at most $MAX_FEEDBACK_TEXT characters" }
    }

    /** A pack id in the canonical lowercase UUID form, so the same pack never has two spellings. */
    fun packId(name: String, value: String) {
        val canonical = try {
            UUID.fromString(value).toString() == value
        } catch (_: IllegalArgumentException) {
            false
        }
        require(canonical) { "$name must be a lowercase UUID" }
    }

    /** Text the server chose (url, hash, prompt): any content up to [max] characters. */
    fun packText(name: String, value: String, max: Int) {
        require(value.length <= max) { "$name must be at most $max characters" }
    }

    /** A dimension id the server chose: 1-128 characters of any content. */
    fun dimensionId(name: String, value: String) {
        require(value.length in 1..MAX_DIMENSION_ID) { "$name must be 1-$MAX_DIMENSION_ID characters" }
    }

    fun packReason(name: String, value: String) {
        require(value.length in 1..MAX_PACK_REASON && value.all { it in 'a'..'z' || it in '0'..'9' || it == '_' }) {
            "$name must be 1-$MAX_PACK_REASON characters of a-z, 0-9 or _"
        }
    }

    private fun noControlOrSlash(name: String, value: String) {
        require(value.none { it.isISOControl() }) { "$name must not contain control characters" }
        require(!value.startsWith('/')) { "$name must not start with /" }
    }
}
