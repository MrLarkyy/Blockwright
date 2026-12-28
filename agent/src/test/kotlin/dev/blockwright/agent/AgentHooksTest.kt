package dev.blockwright.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class AgentHooksTest {
    @ParameterizedTest
    @CsvSource("LOGIC, true", "SNAPSHOT, false", "REFERENCE, false", "NONE, false")
    fun `the macOS window menu call is skipped only where no real window exists`(profile: AgentProfile, skipped: Boolean) {
        assertEquals(skipped, AgentHooks.skipsWindowMenu(profile))
    }
}
