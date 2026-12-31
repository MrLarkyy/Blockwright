package dev.blockwright.protocol.message

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CameraMode {
    @SerialName("first_person") FIRST_PERSON,
    @SerialName("third_person_back") THIRD_PERSON_BACK,
    @SerialName("third_person_front") THIRD_PERSON_FRONT,
    @SerialName("free") FREE,
}
