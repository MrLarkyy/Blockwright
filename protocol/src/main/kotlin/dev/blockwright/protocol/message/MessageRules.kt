package dev.blockwright.protocol.message

internal object MessageRules {
    const val MAX_TEXT = 256
    const val MAX_COORDINATE = 30_000_000.0

    fun coordinate(name: String, value: Double) {
        require(value.isFinite() && value in -MAX_COORDINATE..MAX_COORDINATE) { "$name must be a finite coordinate within ±30000000" }
    }

    /** A chat line or a command: 1-256 characters, no control characters, no leading slash (commands are sent without it). */
    fun text(name: String, value: String) {
        require(value.length in 1..MAX_TEXT) { "$name must be 1-$MAX_TEXT characters" }
        require(value.none { it.isISOControl() }) { "$name must not contain control characters" }
        require(!value.startsWith('/')) { "$name must not start with /" }
    }
}
