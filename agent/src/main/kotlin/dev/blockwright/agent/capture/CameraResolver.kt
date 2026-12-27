package dev.blockwright.agent.capture

import dev.blockwright.protocol.message.CameraView
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

object CameraResolver {
    fun resolve(camera: CameraView, eyeX: Double, eyeY: Double, eyeZ: Double, playerYaw: Float, playerPitch: Float): CameraPose {
        var x = camera.x!!
        var y = camera.y!!
        var z = camera.z!!
        if (camera.relative) {
            // the game's yaw 0 looks along +z, where right is -x
            val angle = Math.toRadians(playerYaw.toDouble())
            val right = x
            val forward = z
            x = eyeX - right * cos(angle) - forward * sin(angle)
            y += eyeY
            z = eyeZ - right * sin(angle) + forward * cos(angle)
        }
        return CameraPose(x, y, z, camera.yaw ?: playerYaw, camera.pitch ?: playerPitch, camera.roll ?: 0f)
    }

    /** Turns a camera already aimed by the client around its view axis and recomputes its axes, as the client's `setRotation` does. */
    fun roll(degrees: Float, rotation: Quaternionf, forwards: Vector3f, up: Vector3f, left: Vector3f) {
        rotation.rotateZ(-Math.toRadians(degrees.toDouble()).toFloat())
        rotation.transform(forwards.set(0f, 0f, -1f))
        rotation.transform(up.set(0f, 1f, 0f))
        rotation.transform(left.set(-1f, 0f, 0f))
    }
}
