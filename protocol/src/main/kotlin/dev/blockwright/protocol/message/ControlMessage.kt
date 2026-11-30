package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable

/** Everything on the control channel; the JSON `type` is the `@SerialName` of the concrete message. */
@Serializable
sealed interface ControlMessage
