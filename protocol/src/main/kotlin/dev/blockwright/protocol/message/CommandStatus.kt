package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CommandStatus {
    /** Sent without waiting for feedback (`feedbackTicks` 0). */
    @SerialName("sent") SENT,
    @SerialName("ok") OK,
    @SerialName("failed") FAILED,
    @SerialName("invalid_syntax") INVALID_SYNTAX,
    @SerialName("no_permission") NO_PERMISSION,
    @SerialName("no_feedback") NO_FEEDBACK,
}
