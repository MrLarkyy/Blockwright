package dev.blockwright.cli

import dev.blockwright.orchestrator.scenario.ScenarioTarget
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class RunOptionsTest {
    @Test
    fun `a file alone is enough`() {
        val options = RunOptions.parse(listOf("a.yaml"))

        assertEquals(listOf(Path.of("a.yaml")), options.files)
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
    fun `missing file, unknown option and missing value are usage errors`() {
        assertThrows<UsageException> { RunOptions.parse(emptyList()) }
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "--nope")) }
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "--server")) }
        assertThrows<UsageException> { RunOptions.parse(listOf("--report-dir")) }
    }

    @Test
    fun `several files and the batch options are read`() {
        val options = RunOptions.parse(
            listOf(
                "a.yaml", "--repeat", "1000", "--until-failure", "--parallel", "16", "--max-clients", "1",
                "--max-memory", "2048", "--report-dir", "out", "--keep-passed", "b.yaml",
            ),
        )

        assertEquals(
            RunOptions(
                listOf(Path.of("a.yaml"), Path.of("b.yaml")), reportDir = Path.of("out"), repeat = 1000,
                untilFailure = true, parallel = 16, maxClients = 1, maxMemoryMiB = 2048, keepPassed = true,
            ),
            options,
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "--repeat 0", "--repeat 1001", "--repeat x", "--parallel 0", "--parallel 17", "--max-clients 0",
            "--max-clients 17", "--max-memory 0", "--max-memory 1.5", "--until-failure", "--keep-passed",
        ],
    )
    fun `a value out of range or an option without the one it needs is a usage error`(arguments: String) {
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml") + arguments.split(" ")) }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "--paper 26.3 --accept-eula --server localhost:25565", "--plugin p.jar", "--accept-eula",
            "--paper ../26.3 --accept-eula", "--paper 26/3 --accept-eula", "--paper",
        ],
    )
    fun `a wrong combination of the server options is a usage error`(arguments: String) {
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml") + arguments.split(" ")) }
    }

    @Test
    fun `--paper without --accept-eula is refused naming the flag and the EULA`() {
        val refusal = assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", "--paper", "26.3")) }

        assertTrue(refusal.message.orEmpty().contains("--accept-eula"), refusal.message)
        assertTrue(refusal.message.orEmpty().contains("https://aka.ms/MinecraftEULA"), refusal.message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["--plugin", "--report-dir", "--agent-jar"])
    fun `a path the file system cannot hold is a usage error`(flag: String) {
        assertThrows<UsageException> { RunOptions.parse(listOf("a.yaml", flag, "bad\u0000.jar")) }
    }

    @Test
    fun `every --plugin is kept in order`() {
        val options = RunOptions.parse(listOf("a.yaml", "--paper", "26.3", "--accept-eula", "--plugin", "b.jar", "--plugin", "a.jar"))

        assertEquals(listOf(Path.of("b.jar"), Path.of("a.jar")), options.plugins)
    }
}
