package dev.blockwright.protocol

import dev.blockwright.protocol.message.ControlMessage

/** The result of reading one frame; [id] is the request id when the frame carried a readable one, so an error can answer it. */
sealed interface Decoded {
    data class Message(val message: ControlMessage) : Decoded

    data class Unknown(val type: String, val id: Long?) : Decoded

    data class Malformed(val reason: String, val id: Long?) : Decoded

    data class Invalid(val reason: String, val id: Long?) : Decoded
}
