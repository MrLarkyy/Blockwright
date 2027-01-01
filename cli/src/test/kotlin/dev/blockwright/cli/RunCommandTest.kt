package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.orchestrator.scenario.ScriptedAgent
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
        val exit = run(RunOptions(listOf(file(dir, "scenario: 1\nname: x\nsteps: []\n"))))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("blockwright: /"), stderr.toString())
        assertEquals(0, stdout.size())
    }

    @Test
    fun `a console step is invalid because the cli has no managed server`(@TempDir dir: Path) {
        val text = valid.replace("- wait: {ticks: 1}", "- console: {command: list}")

        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(listOf(file(dir, text)))))
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("managed server"), stderr.toString())
    }

    @Test
    fun `a missing file exits 2`(@TempDir dir: Path) {
        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(listOf(dir.resolve("absent.yaml")))))
        assertEquals(0, started.get())
    }

    @Test
    fun `a directory instead of a file exits 2`(@TempDir dir: Path) {
        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(listOf(dir))))
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("not a file"), stderr.toString())
    }

    private fun runWithAgent(dir: Path, text: String, reports: Path, answer: (AgentRequest, TestAgentClient) -> AgentReply?): Int {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val player = Thread { ScriptedAgent.join(spawner, "bot1", answer) }.apply { isDaemon = true; start() }
        val exit = run(RunOptions(listOf(file(dir, text)), reportDir = reports)) { ApiServer(ApiConfig(), spawner, endpoint) }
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
    fun `a single run prints server text without its terminal escape sequences`(@TempDir dir: Path) {
        val text = joined.replace("- chat: {message: hello}", "- expect_screen: {screen: ChatScreen}")

        val exit = runWithAgent(dir, text, dir.resolve("reports")) { request, _ -> CurrentScreen(request.id, "Evil\u001b[2JScreen") }

        assertEquals(RunCommand.EXIT_FAILED, exit, stderr.toString())
        assertTrue(stderr.toString().contains("got Evil[2JScreen"), stderr.toString())
        assertFalse(stderr.toString().contains('\u001b'), stderr.toString())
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

        assertEquals(RunCommand.EXIT_INVALID, run(RunOptions(listOf(file(dir, text)))))
        assertEquals(0, started.get())
    }

    private val screenshot = """
        scenario: 0
        name: cli-shot
        server: {host: 127.0.0.1, port: 25565}
        client: {profile: snapshot}
        timeoutSeconds: 30
        steps:
          - screenshot: {name: lobby, width: 16, height: 16}
    """.trimIndent()

    @Test
    fun `a screenshot step without --report-dir exits 2 and starts nothing`(@TempDir dir: Path) {
        val exit = run(RunOptions(listOf(file(dir, screenshot))))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("needs --report-dir"), stderr.toString())
    }

    @Test
    fun `a screenshot run writes the image into the report directory and names it`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint, dir.resolve("client"))
        val player = Thread {
            val client = spawner.next()
            val agent = client.connect()
            agent.send(Joined("bot1"))
            runCatching {
                while (true) {
                    val request = agent.next() as? Screenshot ?: continue
                    val directory = Files.createDirectories(client.screenshotDir!!)
                    Files.write(directory.resolve("${request.id}.png"), png)
                    agent.send(ScreenshotTaken(request.id, 16, 16, png.size.toLong(), 1, 1, true))
                }
            }
        }.apply { isDaemon = true; start() }

        val exit = run(RunOptions(listOf(file(dir, screenshot)), reportDir = reports)) { ApiServer(ApiConfig(), spawner, endpoint) }
        player.join(10_000)

        assertEquals(RunCommand.EXIT_PASSED, exit, stderr.toString())
        val image = reports.resolve("images").resolve("lobby.png")
        assertArrayEquals(png, Files.readAllBytes(image))
        assertTrue(stdout.toString().contains("wrote $image"), stdout.toString())
    }

    @Test
    fun `a client that never joins is an error, reports are written and the sessions end`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")
        var api: ApiServer? = null

        val exit = run(RunOptions(listOf(file(dir, valid)), reportDir = reports)) { fakeApi().also { api = it } }

        assertEquals(RunCommand.EXIT_ERROR, exit, stderr.toString())
        assertEquals(1, started.get())
        assertTrue(stdout.toString().contains("scenario cli-test: error"), stdout.toString())
        assertTrue(Files.isRegularFile(reports.resolve("result.json")))
        assertTrue(Files.isRegularFile(reports.resolve("junit.xml")))
        assertTrue(api!!.sessions.list().all { it.state.name == "ENDED" })
    }

    @Test
    fun `a failed client start prints its cause`(@TempDir dir: Path) {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint).apply { failure = IOException("no space left") }

        val exit = run(RunOptions(listOf(file(dir, joined)))) { ApiServer(ApiConfig(), spawner, endpoint) }

        assertEquals(RunCommand.EXIT_ERROR, exit, stderr.toString())
        assertTrue(stderr.toString().contains("the session ended: start_failed (no space left)"), stderr.toString())
    }

    @Test
    fun `the log named after a refused join is still there when the command has returned`(@TempDir dir: Path) {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint).apply { console = "refused by the server\n" }
        val server = Thread { spawner.next().connect().send(Disconnected("You are not whitelisted")) }
            .apply { isDaemon = true; start() }

        run(RunOptions(listOf(file(dir, joined)))) { ApiServer(ApiConfig(), spawner, endpoint) }
        server.join(10_000)

        val line = stderr.toString().lines().single { it.startsWith("blockwright: client log: ") }
        val log = Path.of(line.removePrefix("blockwright: client log: "))
        val text = Files.readString(log)
        Files.delete(log)
        Files.delete(log.parent)
        assertEquals("refused by the server\n", text)
    }

    @Test
    fun `a start that failed before any client ran names no log`(@TempDir dir: Path) {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint).apply { failure = IOException("no space left") }

        run(RunOptions(listOf(file(dir, joined)))) { ApiServer(ApiConfig(), spawner, endpoint) }

        assertFalse(stderr.toString().contains("client log"), stderr.toString())
    }

    @Test
    fun `a refused join prints the server's reason without its terminal escape sequences`(@TempDir dir: Path) {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val server = Thread { spawner.next().connect().send(Disconnected("\u001b[31mYou are not whitelisted")) }
            .apply { isDaemon = true; start() }

        // A report directory, so the run leaves no temporary log directory behind.
        val exit = run(RunOptions(listOf(file(dir, joined)), reportDir = dir.resolve("reports"))) { ApiServer(ApiConfig(), spawner, endpoint) }
        server.join(10_000)

        assertEquals(RunCommand.EXIT_ERROR, exit, stderr.toString())
        assertTrue(stderr.toString().contains("blockwright: the session ended: start_failed ([31mYou are not whitelisted)"), stderr.toString())
        assertFalse(stderr.toString().contains('\u001b'), stderr.toString())
    }

    @Test
    fun `an api that fails to start is an error`(@TempDir dir: Path) {
        val exit = run(RunOptions(listOf(file(dir, valid)))) { error("no agent jar") }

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

    private val command = """
        scenario: 0
        name: cli-repeat
        server: {host: 127.0.0.1, port: 25565}
        timeoutSeconds: 30
        steps:
          - command: {command: list, expect: ok}
    """.trimIndent()

    /** Three runs of [command]; the clients answer them with [answers], in order. */
    private fun runThrice(dir: Path, vararg answers: CommandStatus, reports: Path? = null): Int {
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val player = Thread {
            answers.forEachIndexed { index, status ->
                ScriptedAgent.join(spawner, "bot${index + 1}") { request, _ -> CommandResult(request.id, status) }
            }
        }.apply { isDaemon = true; start() }
        val options = RunOptions(listOf(file(dir, command)), reportDir = reports, repeat = 3)
        val exit = run(options) { ApiServer(ApiConfig(), spawner, endpoint) }
        player.join(10_000)
        return exit
    }

    @Test
    fun `a test that fails in one of three runs exits 4 and is reported with its rate`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")

        val exit = runThrice(dir, CommandStatus.OK, CommandStatus.NO_PERMISSION, CommandStatus.OK, reports = reports)

        assertEquals(4, exit, stderr.toString())
        assertTrue(stdout.toString().contains("unstable cli-repeat: 2 of 3 passed, 1 failed (33 %)"), stdout.toString())
        assertTrue(Files.isRegularFile(reports.resolve("summary.json")))
    }

    @Test
    fun `a test that fails in every run exits 1`(@TempDir dir: Path) {
        val exit = runThrice(dir, CommandStatus.NO_PERMISSION, CommandStatus.NO_PERMISSION, CommandStatus.NO_PERMISSION)

        assertEquals(1, exit, stderr.toString())
    }

    @Test
    fun `a test that passes in every run exits 0`(@TempDir dir: Path) {
        val exit = runThrice(dir, CommandStatus.OK, CommandStatus.OK, CommandStatus.OK)

        assertEquals(0, exit, stderr.toString())
    }

    @Test
    fun `a run that cannot judge makes the batch exit 3`(@TempDir dir: Path) {
        val options = RunOptions(listOf(file(dir, valid)), repeat = 2)

        assertEquals(3, run(options), stderr.toString())
    }

    @Test
    fun `an interrupted batch writes no summary and no verdict`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")
        val endpoint = AgentEndpoint()
        val spawner = FakeClientSpawner(endpoint)
        val options = RunOptions(listOf(file(dir, command)), reportDir = reports, repeat = 3)
        val running = RunCommand(options, PrintStream(stdout, true), PrintStream(stderr, true)) {
            ApiServer(ApiConfig(), spawner, endpoint)
        }
        val player = Thread {
            ScriptedAgent.join(spawner, "bot1") { _, _ ->
                running.interrupt()
                null
            }
        }.apply { isDaemon = true; start() }

        running.run()
        player.join(10_000)

        assertEquals(1, spawner.requests.size)
        assertFalse(Files.exists(reports.resolve("summary.json")))
        assertFalse(stdout.toString().contains("cli-repeat:"), stdout.toString())
    }

    @Test
    fun `an invalid second file exits 2 naming it and starts nothing`(@TempDir dir: Path) {
        val broken = Files.writeString(dir.resolve("broken.yaml"), "scenario: 1\nname: x\nsteps: []\n")

        val exit = run(RunOptions(listOf(file(dir, valid), broken)))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("broken.yaml: /"), stderr.toString())
    }

    @Test
    fun `two files with one scenario name in different case exit 2`(@TempDir dir: Path) {
        val other = Files.writeString(dir.resolve("other.yaml"), valid.replace("cli-test", "CLI-Test"))

        val exit = run(RunOptions(listOf(file(dir, valid), other)))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
    }

    @Test
    fun `a test with more clients than the limit exits 2`(@TempDir dir: Path) {
        val text = valid.replace("steps:", "clients: {alice: {}, bob: {}}\nsteps:").replace("- wait:", "- client: alice\n    wait:")

        val exit = run(RunOptions(listOf(file(dir, text)), maxClients = 1))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("needs 2 clients"), stderr.toString())
    }

    @Test
    fun `a test needing more memory than --max-memory exits 2`(@TempDir dir: Path) {
        val exit = run(RunOptions(listOf(file(dir, valid)), maxMemoryMiB = 1023))

        assertEquals(RunCommand.EXIT_INVALID, exit)
        assertEquals(0, started.get())
        assertTrue(stderr.toString().contains("needs 1024 MiB"), stderr.toString())
    }

    @Test
    fun `a single plain file writes only its two reports`(@TempDir dir: Path) {
        val reports = dir.resolve("reports")

        runWithAgent(dir, joined, reports) { request, _ -> Done(request.id) }

        val written = Files.list(reports).use { files -> files.map { it.fileName.toString() }.sorted().toList() }
        assertEquals(listOf("junit.xml", "result.json"), written)
    }
}
