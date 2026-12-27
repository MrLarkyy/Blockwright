package dev.blockwright.protocol.message

import dev.blockwright.protocol.message.CameraMode.FIRST_PERSON
import dev.blockwright.protocol.message.CameraMode.FREE
import dev.blockwright.protocol.message.CameraMode.THIRD_PERSON_BACK
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class CameraViewTest {
    @Test
    fun `combinations and values the client cannot draw are refused`(): Unit {
        val refused = listOf<() -> CameraView>(
            { CameraView(FREE) },
            { CameraView(FREE, x = 1.0, y = 2.0) },
            { CameraView(FIRST_PERSON, x = 1.0, y = 2.0, z = 3.0) },
            { CameraView(THIRD_PERSON_BACK, yaw = 10f) },
            { CameraView(THIRD_PERSON_BACK, pitch = 10f) },
            { CameraView(FIRST_PERSON, roll = 10f) },
            { CameraView(FIRST_PERSON, relative = true) },
            { CameraView(FREE, Double.NaN, 0.0, 0.0) },
            { CameraView(FREE, 30_000_001.0, 0.0, 0.0) },
            { CameraView(FREE, 0.0, 257.0, 0.0, relative = true) },
            { CameraView(FREE, 0.0, 0.0, 0.0, yaw = 361f) },
            { CameraView(FREE, 0.0, 0.0, 0.0, pitch = -91f) },
            { CameraView(FREE, 0.0, 0.0, 0.0, roll = 181f) },
            { CameraView(FIRST_PERSON, fov = 9f) },
            { CameraView(FIRST_PERSON, fov = 151f) },
            { CameraView(FIRST_PERSON, fov = Float.NaN) },
        )
        refused.forEach { build -> assertThrows(IllegalArgumentException::class.java) { build() } }
    }

    @Test
    fun `the limits themselves are accepted`(): Unit {
        CameraView(FREE, 256.0, -256.0, 256.0, relative = true, yaw = -360f, pitch = 90f, roll = -180f, fov = 10f)
        CameraView(FREE, 30_000_000.0, 0.0, -30_000_000.0)
        CameraView(THIRD_PERSON_BACK, fov = 150f)
    }
}
