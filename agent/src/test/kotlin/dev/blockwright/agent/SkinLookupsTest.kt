package dev.blockwright.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SkinLookupsTest {
    @Test
    fun `only an offline identity blocks the lookup and every block is counted`() {
        val before = SkinLookups.blockedCount
        assertTrue(SkinLookups.onLookup(AgentIdentity.OFFLINE))
        assertFalse(SkinLookups.onLookup(AgentIdentity.MICROSOFT))
        assertFalse(SkinLookups.onLookup(AgentIdentity.UNSET))
        assertEquals(before + 1, SkinLookups.blockedCount)
    }

    @Test
    fun `the identity property parses and an unknown value fails`() {
        assertEquals(AgentIdentity.OFFLINE, AgentIdentity.parse("offline"))
        assertEquals(AgentIdentity.MICROSOFT, AgentIdentity.parse(" microsoft "))
        assertEquals(AgentIdentity.UNSET, AgentIdentity.parse(null))
        assertThrows(IllegalArgumentException::class.java) { AgentIdentity.parse("premium") }
    }
}
