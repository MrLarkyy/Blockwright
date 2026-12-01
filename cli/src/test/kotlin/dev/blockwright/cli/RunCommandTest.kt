package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.orchestrator.scenario.ScriptedAgent
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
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
    fun `a directory instead of a file exits 2`(@TempDir dir: Path) {
        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(dir)))
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("not a file"), stderr.toString())
    }

    private fun runWithAgent(dir: Path, text: String, reports: Path, answer: (AgentRequest, TestAgentClient) -> AgentReply?): Int {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val player = Thread { ScriptedAgent.join(spawner, "bot1", answer) }.apply { isDaemon = true; start() }
        val exit = run(RunOptions(file(dir, text), reportDir = reports)) { ApiServer(ApiConfig(), spawner, endpoint) }
        player.join(10_000)
        return exit
    }

    private val joined = """
        scenario: 0
        name: cli-run
        server: {host: 127.0.0.1, port: 25565}
        timeoutSeconds: 30
        steps:
          - chat: {message: hello}
          - wait: {ticks: 1}
    """.trimIndent()

    @Test
    fun `a run that holds exits 0 and writes a passed result`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")

        val exit = runWithAgent(dir, joined, reports) { request, _ -> Done(request.id) }

        assertEquals(RunCommand.EXIT_PASSED, exit, stderr.toString())
        assertTrue(Files.readString(reports.resolve("result.json")).contains("\"status\": \"passed\""))
        assertTrue(stdout.toString().contains("scenario cli-run: passed"), stdout.toString())
    }

    @Test
    fun `a second login is a reconnect finding and exits 1`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")

        val exit = runWithAgent(dir, joined, reports) { request, agent ->
            agent.send(LevelLoading(LevelTrigger.LOGIN, "minecraft:overworld"))
            agent.send(LevelLoading(LevelTrigger.LOGIN, "minecraft:overworld"))
            Done(request.id)
        }

        assertEquals(RunCommand.EXIT_FAILED, exit, stderr.toString())
        assertTrue(Files.readString(reports.resolve("result.json")).contains("\"cause\": \"reconnect\""))
        assertTrue(Files.readString(reports.resolve("junit.xml")).contains("<failure"))
        assertTrue(stderr.toString().contains("reconnect"), stderr.toString())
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
