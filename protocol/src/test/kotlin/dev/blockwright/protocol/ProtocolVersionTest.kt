package dev.blockwright.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ProtocolVersionTest {
    @Test
    fun `the current version is accepted`() {
        assertNull(ProtocolVersion.check(ProtocolVersion.CURRENT))
    }

    @Test
    fun `the current version is 5`() {
        assertEquals(5, ProtocolVersion.CURRENT)
    }

    @Test
    fun `version 0 is refused`() {
        assertEquals("agent speaks protocol 0, orchestrator 5", ProtocolVersion.check(0))
    }

    @Test
    fun `a mismatch names both versions`() {
        assertEquals("agent speaks protocol 2, orchestrator 0", ProtocolVersion.check(2, supported = 0))
        assertEquals("agent speaks protocol 0, orchestrator 2", ProtocolVersion.check(0, supported = 2))
    }
}
