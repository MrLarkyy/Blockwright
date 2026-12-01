package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The packet that makes the client load a level: a login (first or repeated) or a respawn. */
@Serializable
enum class LevelTrigger {
    @SerialName("login") LOGIN,
    @SerialName("respawn") RESPAWN,
}
