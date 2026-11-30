package dev.blockwright.agent.control

/** Texts the server or a resource pack controls (names, titles, kick reasons) are cut before they go on the channel. */
object ControlText {
    const val MAX_CHARS = 256

    fun cap(text: String, max: Int = MAX_CHARS): String {
        if (text.length <= max) return text
        val end = if (Character.isHighSurrogate(text[max - 1])) max - 1 else max
        return text.substring(0, end)
    }
}
