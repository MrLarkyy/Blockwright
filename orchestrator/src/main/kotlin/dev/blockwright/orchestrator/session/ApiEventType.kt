package dev.blockwright.orchestrator.session

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ApiEventType {
    @SerialName("session_started") SESSION_STARTED,
    @SerialName("session_ready") SESSION_READY,
    @SerialName("session_ended") SESSION_ENDED,
    @SerialName("joined") JOINED,
    @SerialName("disconnected") DISCONNECTED,
    @SerialName("screen_changed") SCREEN_CHANGED,
    @SerialName("stopping") STOPPING,
    @SerialName("system_message") SYSTEM_MESSAGE,
}
