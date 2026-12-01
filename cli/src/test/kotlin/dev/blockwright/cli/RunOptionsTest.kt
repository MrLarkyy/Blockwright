package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.ScenarioTarget
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RunOptionsTest {
    @Test
    fun `a file alone is enough`() {
        val options = RunOptions.parse(listOf("a.yaml"))

        assertEquals(Path.of("a.yaml"), options.file)
        assertNull(options.server)
        assertNull(options.reportDir)
    }

    @Test
    fun `server, report dir and agent jar are read in any order`() {
        val options = RunOptions.parse(listOf("--report-dir", "out", "a.yaml", "--server", "play.example.org:25566", "--agent-jar", "agent.jar"))

        assertEquals(ScenarioTarget("play.example.org", 25566), options.server)
        assertEquals(Path.of("out"), options.reportDir)
        assertEquals(Path.of("agent.jar"), options.agentJar)
    }

    @Test
    fun `a bad server is a usage error`() {
        listOf("localhost", "localhost:0", "localhost:65536", "localhost:x", ":25565", "a b:25565", "h/x:1").forEach {
            assertThrows<UsageException>(it) { RunOptions.parse(listOf("a.yaml", "--server", it)) }
        }
    }

    @Test
    fun `missing file, second file, unknown option and missing value are usage errors`() {
        assertThrows<UsageException> { RunOptions.parse(emptyList()) }
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "b.yaml")) }
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "--nope")) }
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "--server")) }
        assertThrows<UsageException> { RunOptions.parse(listOf("--report-dir")) }
    }
}
