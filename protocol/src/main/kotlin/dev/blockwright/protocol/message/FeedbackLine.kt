package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** One system message received while a command was pending; [key] is the first translation key in the message. */
@Serializable
data class FeedbackLine(val text: String, val key: String? = null) {
    init {
        MessageRules.feedbackText("text", text)
        key?.let { MessageRules.feedbackText("key", it) }
    }
}
