package dev.blockwright.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class AgentProfileTest {
    @Test
    fun absentPropertyLeavesTheClientUntouched() {
        assertEquals(AgentProfile.NONE, AgentProfile.parse(null))
        assertEquals(AgentProfile.NONE, AgentProfile.parse(" "))
        assertFalse(AgentProfile.NONE.cutsNonRender)
        assertFalse(AgentProfile.NONE.cutsGpu)
    }

    @Test
    fun onlyLogicCutsTheGpuAndSnapshotCutsTheRest() {
        assertEquals(AgentProfile.LOGIC, AgentProfile.parse("logic"))
        assertEquals(AgentProfile.REFERENCE, AgentProfile.parse("reference"))
        assertEquals(AgentProfile.SNAPSHOT, AgentProfile.parse("snapshot"))
        assertTrue(AgentProfile.LOGIC.cutsNonRender)
        assertTrue(AgentProfile.LOGIC.cutsGpu)
        assertTrue(AgentProfile.SNAPSHOT.cutsNonRender)
        assertFalse(AgentProfile.SNAPSHOT.cutsGpu)
        assertFalse(AgentProfile.REFERENCE.cutsNonRender)
        assertFalse(AgentProfile.REFERENCE.cutsGpu)
    }

    @Test
    fun unknownProfileFailsInsteadOfRunningUncut() {
        val error = assertThrows<IllegalArgumentException> { AgentProfile.parse("logci") }
        assertTrue("logci" in error.message!!)
        assertTrue("snapshot" in error.message!!)
    }
}
