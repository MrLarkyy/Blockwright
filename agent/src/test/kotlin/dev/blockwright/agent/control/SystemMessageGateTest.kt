package dev.blockwright.agent.control

import dev.blockwright.protocol.message.SystemMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SystemMessageGateTest {
    private val sent = mutableListOf<SystemMessage>()
    private val gate = SystemMessageGate({ sent += it })

    @Test
    fun `twenty messages in one tick send eight`() {
        repeat(20) { gate.offer(SystemLine("m$it")) }
        assertEquals((0 until 8).map { SystemMessage("m$it") }, sent)
    }

    @Test
    fun `the next tick allows eight more`() {
        repeat(20) { gate.offer(SystemLine("a")) }
        gate.tick()
        repeat(20) { gate.offer(SystemLine("b")) }
        assertEquals(16, sent.size)
    }

    @Test
    fun `text and key are cut before they go out`() {
        gate.offer(SystemLine("x".repeat(400), "k", true))
        assertEquals(SystemMessage("x".repeat(256), "k"), sent.single())
    }
}
