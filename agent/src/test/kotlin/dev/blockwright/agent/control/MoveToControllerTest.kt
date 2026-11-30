package dev.blockwright.agent.control

import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.MoveTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MoveToControllerTest {
    private class Body(override var x: Double = 0.0, override var z: Double = 0.0) : MoveBody {
        override var onGround = true
        override var horizontalCollision = false
        var yaw = 0f
        override fun faceYaw(degrees: Float) { yaw = degrees }
    }

    private class Keys : MoveKeys {
        var forward = false
        var jump = false
        var holds = 0
        override fun hold(forward: Boolean, jump: Boolean) {
            this.forward = forward
            this.jump = jump
            holds++
        }
    }

    private val finished = mutableListOf<ControlMessage>()
    private val body = Body()
    private val keys = Keys()

    @Test
    fun `holds forward and turns towards the target without moving the body`(): Unit {
        val mover = MoveToController()
        assertTrue(mover.start(MoveTo(1, 0.0, 64.0, 10.0), finished::add))
        mover.tick(body)
        mover.apply(keys)
        assertTrue(keys.forward)
        assertFalse(keys.jump)
        assertEquals(0f, body.yaw, 1e-6f)
        assertEquals(0.0, body.z)
        assertTrue(finished.isEmpty())
    }

    @Test
    fun `arriving within the tolerance ends with done and releases the keys once`(): Unit {
        val mover = MoveToController()
        mover.start(MoveTo(1, 0.0, 64.0, 10.0, tolerance = 0.5), finished::add)
        mover.tick(body)
        body.z = 9.8
        mover.tick(body)
        assertEquals(listOf<ControlMessage>(Done(1)), finished)
        assertFalse(mover.isActive)
        mover.apply(keys)
        assertFalse(keys.forward)
        assertEquals(1, keys.holds)
        mover.apply(keys)
        assertEquals(1, keys.holds)
    }

    @Test
    fun `jumps when blocked on the ground`(): Unit {
        val mover = MoveToController()
        mover.start(MoveTo(1, 0.0, 64.0, 10.0), finished::add)
        body.horizontalCollision = true
        mover.tick(body)
        mover.apply(keys)
        assertTrue(keys.jump)
    }

    @Test
    fun `no progress fails with move_failed`(): Unit {
        val mover = MoveToController(stuckTicks = 3)
        mover.start(MoveTo(7, 0.0, 64.0, 10.0), finished::add)
        repeat(5) { mover.tick(body) }
        assertEquals(ErrorMessage(ErrorCode.MOVE_FAILED, "no progress for 3 ticks", 7), finished.single())
        assertFalse(mover.isActive)
    }

    @Test
    fun `the timeout fails even while the player progresses`(): Unit {
        val mover = MoveToController()
        mover.start(MoveTo(2, 0.0, 64.0, 100.0, timeoutTicks = 3), finished::add)
        repeat(4) {
            body.z += 1.0
            mover.tick(body)
        }
        assertEquals(ErrorCode.MOVE_FAILED, (finished.single() as ErrorMessage).code)
    }

    @Test
    fun `a second walk is refused while one runs and cancel fails the running one`(): Unit {
        val mover = MoveToController()
        assertTrue(mover.start(MoveTo(1, 0.0, 64.0, 10.0), finished::add))
        assertFalse(mover.start(MoveTo(2, 0.0, 64.0, 10.0), finished::add))
        mover.cancel("the player left the world")
        assertEquals(ErrorMessage(ErrorCode.MOVE_FAILED, "the player left the world", 1), finished.single())
        mover.cancel("again")
        assertEquals(1, finished.size)
    }

    @Test
    fun `an idle controller never touches the keys`(): Unit {
        MoveToController().apply(keys)
        assertEquals(0, keys.holds)
    }
}
