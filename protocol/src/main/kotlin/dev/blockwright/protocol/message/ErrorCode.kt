package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ErrorCode {
    @SerialName("unknown_message") UNKNOWN_MESSAGE,
    @SerialName("malformed") MALFORMED,
    @SerialName("invalid_message") INVALID_MESSAGE,
    @SerialName("not_in_world") NOT_IN_WORLD,
    @SerialName("busy") BUSY,
    @SerialName("move_failed") MOVE_FAILED,
    @SerialName("no_answer") NO_ANSWER,
    @SerialName("version_mismatch") VERSION_MISMATCH,
    @SerialName("handshake_required") HANDSHAKE_REQUIRED,
    @SerialName("too_large") TOO_LARGE,
    @SerialName("internal_error") INTERNAL_ERROR,
    @SerialName("unsupported") UNSUPPORTED,
    @SerialName("no_tooltip") NO_TOOLTIP,
    @SerialName("camera_unavailable") CAMERA_UNAVAILABLE,
}
