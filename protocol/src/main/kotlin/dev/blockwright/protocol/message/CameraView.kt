package dev.blockwright.protocol.message

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Where a [Screenshot] is taken from. `free` puts the camera at [x], [y], [z] (world coordinates, or right/up/forward from
 * the player's eye when [relative]); a missing angle is the player's, a missing roll is 0.
 */
@Serializable
data class CameraView(
    val mode: CameraMode,
    val x: Double? = null,
    val y: Double? = null,
    val z: Double? = null,
    val relative: Boolean = false,
    val yaw: Float? = null,
    val pitch: Float? = null,
    val roll: Float? = null,
    val fov: Float? = null,
) {
    init {
        val position = listOf(x, y, z)
        if (mode == CameraMode.FREE) {
            require(position.all { it != null }) { "a free camera needs x, y and z" }
            val limit = if (relative) MAX_OFFSET else MessageRules.MAX_COORDINATE
            require(position.all { abs(it!!) <= limit }) { "x, y and z must be within ±${limit.toLong()}" }
        } else {
            require(position.all { it == null } && !relative) { "x, y, z and relative need a free camera" }
            require(yaw == null && pitch == null && roll == null) { "yaw, pitch and roll need a free camera" }
        }
        requireWithin("yaw", yaw, -MAX_YAW, MAX_YAW)
        requireWithin("pitch", pitch, -MAX_PITCH, MAX_PITCH)
        requireWithin("roll", roll, -MAX_ROLL, MAX_ROLL)
        requireWithin("fov", fov, MIN_FOV, MAX_FOV)
    }

    private fun requireWithin(name: String, value: Float?, min: Float, max: Float) {
        require(value == null || value in min..max) { "$name must be $min to $max" }
    }

    companion object {
        const val MAX_OFFSET = 256.0
        const val MAX_YAW = 360f
        const val MAX_PITCH = 90f
        const val MAX_ROLL = 180f
        const val MIN_FOV = 10f
        const val MAX_FOV = 150f
    }
}
