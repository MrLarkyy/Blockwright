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
    fun `a mismatch names both versions`() {
        assertEquals("agent speaks protocol 1, orchestrator 0", ProtocolVersion.check(1))
        assertEquals("agent speaks protocol 0, orchestrator 1", ProtocolVersion.check(0, supported = 1))
    }
}
