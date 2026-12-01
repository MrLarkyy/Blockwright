package dev.blockwright.protocol

/** How a client answers every resource pack a server offers; [wire] is the value of `blockwright.resourcePackPolicy` and of the API option. */
enum class ResourcePackPolicy(val wire: String) {
    ACCEPT("accept"),
    DECLINE("decline"),
    FAIL_DOWNLOAD("fail_download"),
    TIMEOUT("timeout"),
    ;

    companion object {
        /** An unknown value fails: a typo must not silently pick a different answer to the server. */
        fun parse(value: String): ResourcePackPolicy =
            entries.firstOrNull { it.wire == value.trim() }
                ?: throw IllegalArgumentException("unknown resource pack policy '$value', expected ${entries.joinToString(" | ") { it.wire }}")
    }
}
