package dev.blockwright.agent.capture

/** A free camera resolved to the world: position and angles in degrees. */
data class CameraPose(val x: Double, val y: Double, val z: Double, val yaw: Float, val pitch: Float, val roll: Float)
