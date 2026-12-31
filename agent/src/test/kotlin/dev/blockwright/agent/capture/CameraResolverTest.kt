package dev.blockwright.agent.capture

import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import org.joml.Quaternionf
import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.api.Test

class CameraResolverTest {
    /** 2 right, 1 up and 3 forward of an eye at 10, 64, 20; facing south (yaw 0) right is west. */
    @ParameterizedTest
    @CsvSource("0, 8, 23", "90, 7, 18", "180, 12, 17")
    fun `a relative offset follows the player's yaw`(yaw: Float, x: Double, z: Double): Unit {
        val pose = CameraResolver.resolve(CameraView(CameraMode.FREE, 2.0, 1.0, 3.0, relative = true), 10.0, 64.0, 20.0, yaw, 5f)
        assertEquals(x, pose.x, 1e-9)
        assertEquals(65.0, pose.y, 1e-9)
        assertEquals(z, pose.z, 1e-9)
    }

    @Test
    fun `an absolute camera without angles looks where the player looks`(): Unit {
        val pose = CameraResolver.resolve(CameraView(CameraMode.FREE, 1.0, 2.0, 3.0), 10.0, 64.0, 20.0, 45f, -10f)
        assertEquals(CameraPose(1.0, 2.0, 3.0, 45f, -10f, 0f), pose)
    }

    /** A camera looking along -z has +x on its right: rolled 90 degrees clockwise its top points there. */
    @Test
    fun `a positive roll tilts the top of the picture to the right`(): Unit {
        val forwards = Vector3f()
        val up = Vector3f()
        CameraResolver.roll(90f, Quaternionf(), forwards, up, Vector3f())
        assertEquals(1f, up.x, 1e-6f)
        assertEquals(0f, up.y, 1e-6f)
        assertEquals(-1f, forwards.z, 1e-6f)
    }
}
