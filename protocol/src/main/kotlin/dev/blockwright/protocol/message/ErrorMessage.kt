package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Either direction; [id] is the request it answers, absent for handshake and framing errors. */
@Serializable
@SerialName("error")
data class ErrorMessage(val code: ErrorCode, val message: String, val id: Long? = null) : ControlMessage
