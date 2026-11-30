package dev.blockwright.agent.control

import kotlin.math.atan2
import kotlin.math.hypot

/** Minecraft's angles: yaw 0 faces +z and grows clockwise seen from above; pitch is negative looking up. */
object LookAngles {
    fun yaw(dx: Double, dz: Double): Float = Math.toDegrees(atan2(-dx, dz)).toFloat()

    fun pitch(dx: Double, dy: Double, dz: Double): Float = (-Math.toDegrees(atan2(dy, hypot(dx, dz)))).toFloat()
}
