package dev.blockwright.agent.capture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FrameCounterTest {
    @Test
    fun `counts only the frames reported as rendered`(): Unit {
        val counter = FrameCounter()
        assertEquals(0, counter.total)
        repeat(3) { counter.onRendered() }
        assertEquals(3, counter.total)
    }
}
