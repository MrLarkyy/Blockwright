package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RunCommandTest {
    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()
    private val started = AtomicInteger()

    private fun run(options: RunOptions, start: (RunOptions) -> ApiServer = { fakeApi() }): Int =
        RunCommand(options, PrintStream(stdout, true), PrintStream(stderr, true)) { started.incrementAndGet(); start(it) }.run()

    private fun fakeApi(): ApiServer {
        val endpoint = AgentEndpoint()
        return ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint)
    }

    private fun file(dir: Path, text: String): Path = Files.writeString(dir.resolve("s.yaml"), text)

    private val valid = """
        scenario: 0
        name: cli-test
        server: {host: 127.0.0.1, port: 25565}
        timeoutSeconds: 1
        steps:
          - wait: {ticks: 1}
    """.trimIndent()

    @Test
    fun `an invalid scenario exits 2 with its problems and starts nothing`(@TempDir dir: Path) {
        val exit = run(RunOptions(file(dir, "scenario: 1\nname: x\nsteps: []\n")))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("blockwright: /"), stderr.toString())
        assertEquals(0, stdout.size())
    }

    @Test
    fun `a console step is invalid because the cli has no managed server`(@TempDir dir: Path) {
        val text = valid.replace("- wait: {ticks: 1}", "- console: {command: list}")

        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(file(dir, text))))
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("managed server"), stderr.toString())
    }

    @Test
    fun `a missing file exits 2`(@TempDir dir: Path) {
        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(dir.resolve("absent.yaml"))))
        assertEquals(0, started.get())
    }

    @Test
    fun `a scenario without a server is invalid until --server names one`(@TempDir dir: Path) {
        val text = valid.replace("server: {host: 127.0.0.1, port: 25565}\n", "")

        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(file(dir, text))))
        assertEquals(0, started.get())
    }

    @Test
    fun `a client that never joins is an error, reports are written and the sessions end`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")
        var api: ApiServer? = null

        val exit = run(RunOptions(file(dir, valid), reportDir = reports)) { fakeApi().also { api = it } }

        assertEquals(RunCommand.EXIT_ERROR, exit, stderr.toString())
        assertEquals(1, started.get())
        assertTrue(stdout.toString().contains("scenario cli-test: error"), stdout.toString())
        assertTrue(Files.isRegularFile(reports.resolve("result.json")))
        assertTrue(Files.isRegularFile(reports.resolve("junit.xml")))
        assertTrue(api!!.sessions.list().all { it.state.name == "ENDED" })
    }

    @Test
    fun `an api that fails to start is an error`(@TempDir dir: Path) {
        val exit = run(RunOptions(file(dir, valid))) { error("no agent jar") }

        assertEquals(RunCommand.EXIT_ERROR, exit)
        assertTrue(stderr.toString().contains("no agent jar"), stderr.toString())
    }

    @Test
    fun `the command line routes run and reports a usage error with exit 2`() {
        val err = ByteArrayOutputStream()
        val cli = BlockwrightCli(emptyMap(), System.`in`, ByteArrayOutputStream(), PrintStream(err, true))

        assertEquals(BlockwrightCli.EXIT_USAGE, cli.run(listOf("run")))
        assertTrue(err.toString().contains("blockwright run FILE"), err.toString())
    }
}
