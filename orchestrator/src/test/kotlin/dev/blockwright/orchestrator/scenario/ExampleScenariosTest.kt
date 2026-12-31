package dev.blockwright.orchestrator.scenario

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ExampleScenariosTest {
    private fun cases() = ExampleScenarios.files().flatMap { ScenarioLoader.loadCases(it, ScenarioLoadOptions()) }

    @Test
    fun `the examples cover joining, commands, the resource pack policy and the detector`() {
        val names = cases().map { it.scenario.name }.toSet()

        assertEquals(emptySet<String>(), setOf("join", "command", "resource-pack-policy", "loading-screens") - names)
    }

    // Loading without a --server and without a managed server is what refuses a file the command line cannot run as it is.
    @Test
    fun `no example needs a report directory`() {
        val withScreenshot = cases().filter { case -> case.scenario.steps.any { it is ScreenshotStep } }

        assertEquals(emptyList<String>(), withScreenshot.map { it.title })
    }
}
