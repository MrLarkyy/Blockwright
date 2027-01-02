package dev.blockwright.cli

import dev.blockwright.cli.RunFixtures.file
import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.orchestrator.scenario.ScenarioServer
import dev.blockwright.orchestrator.scenario.ScenarioTarget
import dev.blockwright.orchestrator.scenario.ScriptedAgent
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.serverrunner.ConsoleResult
import dev.blockwright.serverrunner.ConsoleStatus
import dev.blockwright.serverrunner.ServerRunnerException
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class RunPaperTest {
    @TempDir
    lateinit var dir: Path

    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()
    private val endpoint = AgentEndpoint()
    private val spawner = FakeClientSpawner(endpoint)

    /** What was closed, in order. */
    private val closed = CopyOnWriteArrayList<String>()
    private val calls = CopyOnWriteArrayList<String>()
    private val logDirectories = CopyOnWriteArrayList<Path>()
    private var apiStarts = 0
    private var consoleStatus = ConsoleStatus.OK
    private lateinit var agentJar: Path

    @BeforeEach
    fun writeAgentJar() {
        agentJar = Files.writeString(dir.resolve("agent.jar"), "agent")
    }

    @AfterEach
    fun removeKeptLogs() {
        logDirectories.forEach { it.toFile().deleteRecursively() }
    }

    private val steps = """
        scenario: 0
        name: cli-paper
        server: {host: 192.0.2.1, port: 1234}
        timeoutSeconds: 30
        steps:
          - op: {name: steve}
          - console: {command: list, expect: OK}
    """.trimIndent()

    private fun options(repeat: Int = 1, reportDir: Path? = null) = RunOptions(
        listOf(file(dir, steps)), reportDir = reportDir, agentJar = agentJar, repeat = repeat, paper = "1.0", acceptEula = true,
    )

    private fun fakeServer(): RunServer {
        val scenarioServer = object : ScenarioServer {
            override fun console(command: String): ConsoleResult {
                calls += "console $command"
                return ConsoleResult(command, "", consoleStatus, null, false)
            }

            override fun op(name: String): ConsoleResult {
                calls += "op $name"
                return ConsoleResult("op $name", "", ConsoleStatus.OK, null, false)
            }
        }
        return RunServer(ScenarioTarget("127.0.0.1", 40000), scenarioServer) { closed += "server" }
    }

    /** A start that leaves a log, as the real server does. */
    private fun startedServer(logs: Path): RunServer {
        // Path is itself iterable, so `+=` would be ambiguous.
        logDirectories.add(logs)
        Files.writeString(Files.createDirectories(logs).resolve("console.log"), "ready")
        return fakeServer()
    }

    private fun command(
        options: RunOptions,
        startApi: () -> ApiServer = { ApiServer(ApiConfig(), spawner, endpoint, onClose = { closed += "api" }) },
        startServer: (Path) -> RunServer = ::startedServer,
    ) = RunCommand(
        options, PrintStream(stdout, true), PrintStream(stderr, true),
        startApi = { apiStarts++; startApi() },
        startServer = { _, logs -> startServer(logs) },
    )

    /** Runs with [clients] clients joining one after the other. */
    private fun runWithClients(command: RunCommand, clients: Int = 1): Int {
        val player = Thread { repeat(clients) { ScriptedAgent.join(spawner, "bot${it + 1}") { request, _ -> Done(request.id) } } }
            .apply { isDaemon = true; start() }
        val exit = command.run()
        player.join(10_000)
        return exit
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2])
    fun `console and op steps reach the started server in a single run and in a batch`(runs: Int) {
        val exit = runWithClients(command(options(repeat = runs)), clients = runs)

        assertEquals(0, exit, stderr.toString())
        assertEquals(List(runs) { listOf("op steve", "console list") }.flatten(), calls.toList())
    }

    @Test
    fun `the client joins the started server although the file names another`() {
        runWithClients(command(options()))

        assertEquals("127.0.0.1" to 40000, spawner.requests.single().let { it.host to it.port })
    }

    @Test
    fun `a server version other than the client's is warned about and still run`() {
        val exit = runWithClients(command(options()))

        assertEquals(0, exit, stderr.toString())
        assertTrue(stderr.toString().contains("the server is Paper 1.0"), stderr.toString())
    }

    @Test
    fun `a bad plugin jar exits 2 before a server or the api is started`() {
        val plugin = Files.writeString(dir.resolve("bad.jar"), "not a zip")

        val exit = command(options().copy(plugins = listOf(plugin))).run()

        assertEquals(2, exit, stderr.toString())
        assertTrue(stderr.toString().contains("is not a jar archive"), stderr.toString())
        assertEquals(emptyList<Path>(), logDirectories.toList())
        assertEquals(0, apiStarts)
    }

    @Test
    fun `a missing agent jar exits 3 without starting a server`() {
        val exit = command(options().copy(agentJar = dir.resolve("absent.jar"))).run()

        assertEquals(3, exit, stderr.toString())
        assertEquals(emptyList<Path>(), logDirectories.toList())
    }

    @ParameterizedTest
    @CsvSource("OK, 0", "FAILED, 1")
    fun `the server is closed once and after the api`(status: ConsoleStatus, expectedExit: Int) {
        consoleStatus = status

        val exit = runWithClients(command(options()))

        assertEquals(expectedExit, exit, stderr.toString())
        assertEquals(listOf("api", "server"), closed.toList())
    }

    @Test
    fun `the server is closed when the api fails to start`() {
        val exit = command(options(), startApi = { error("no port") }).run()

        assertEquals(3, exit, stderr.toString())
        assertEquals(listOf("server"), closed.toList())
    }

    @Test
    fun `a failed server start exits 3 and prints the server's lines without control characters`() {
        val exit = command(options(), startServer = { throw ServerRunnerException("not ready:\n\u001b[31mboom\u0007") }).run()

        assertEquals(3, exit)
        assertTrue(stderr.toString().contains("blockwright: [31mboom"), stderr.toString())
        assertFalse(stderr.toString().any { it == '\u001b' || it == '\u0007' }, stderr.toString())
    }

    @Test
    fun `a stop while the server starts interrupts the start and starts no api`() {
        val entered = CountDownLatch(1)
        var exit: Int? = null
        val running = command(options(), startServer = {
            entered.countDown()
            CountDownLatch(1).await()
            fakeServer()
        })
        val run = Thread { exit = running.run() }.apply { isDaemon = true; start() }
        entered.await(10, TimeUnit.SECONDS)

        running.interrupt()
        run.join(10_000)

        assertEquals(3, exit, stderr.toString())
        assertEquals(0, apiStarts)
        assertFalse(stderr.toString().contains("InterruptedException"), stderr.toString())
    }

    /** Stops [command] from another thread and returns once that stop has interrupted the caller. */
    private fun awaitStop(command: RunCommand) {
        Thread { command.interrupt() }.apply { isDaemon = true }.start()
        try {
            // Bounded, so a stop that never interrupts fails the run instead of hanging it.
            CountDownLatch(1).await(30, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            // the stop arrived; the server is ready all the same
        }
    }

    /** Stops [command] and returns once that stop, its flag set, waits for the client that is still stopping. */
    private fun stopAndAwaitItsWaitForTheClient(command: RunCommand) {
        val stop = Thread { command.interrupt() }.apply { isDaemon = true; start() }
        while (stop.state != Thread.State.WAITING && stop.isAlive) Thread.onSpinWait()
    }

    @Test
    fun `a server that is ready as the stop arrives is closed and no api is started`() {
        lateinit var running: RunCommand
        running = command(options(), startServer = { logs ->
            awaitStop(running)
            startedServer(logs)
        })

        val exit = running.run()

        assertEquals(3, exit, stderr.toString())
        assertEquals(listOf("server"), closed.toList())
        assertEquals(0, apiStarts)
        assertFalse(Files.exists(logDirectories.single()))
    }

    @Test
    fun `a stopped single run writes no report`() {
        val reports = dir.resolve("reports")
        val running = command(options(reportDir = reports).copy(files = listOf(file(dir, steps.replace("- op: {name: steve}", "- chat: {message: hello}")))))
        val player = Thread {
            ScriptedAgent.join(spawner, "bot1") { _, _ ->
                running.interrupt()
                null
            }
        }.apply { isDaemon = true; start() }

        val exit = running.run()
        player.join(10_000)

        assertEquals(3, exit, stderr.toString())
        assertFalse(Files.exists(reports.resolve("result.json")))
        assertFalse(Files.exists(reports.resolve("junit.xml")))
    }

    @Test
    fun `a stop after a client was refused leaves no client log behind`() {
        val console = "stopped-run-${UUID.randomUUID()}\n"
        val stopGate = CountDownLatch(1)
        spawner.console = console
        spawner.stopGate = stopGate
        val running = command(options())
        val player = Thread {
            val client = spawner.next()
            client.connect().send(Disconnected("not whitelisted"))
            client.stopEntered.get(10, TimeUnit.SECONDS)
            stopAndAwaitItsWaitForTheClient(running)
            stopGate.countDown()
        }.apply { isDaemon = true; start() }

        running.run()
        player.join(10_000)

        // The path is never printed, so the temporary folder is the only place to look.
        val left = Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("blockwright-logs-*")
            .map { it.resolve("client.log") }
            .filter { Files.isRegularFile(it) && Files.readString(it) == console }
        assertEquals(emptyList<Path>(), left)
    }

    @Test
    fun `a stop after the client log was written removes the unnamed log`() {
        val console = "stopped-run-${UUID.randomUUID()}\n"
        spawner.console = console
        val running = command(options())
        val player = Thread {
            val client = spawner.next()
            client.onLogKept = { running.interrupt() }
            client.connect().send(Disconnected("not whitelisted"))
        }.apply { isDaemon = true; start() }

        running.run()
        player.join(10_000)

        val left = Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("blockwright-logs-*")
            .map { it.resolve("client.log") }
            .filter { Files.isRegularFile(it) && Files.readString(it) == console }
        assertEquals(emptyList<Path>(), left)
    }

    @Test
    fun `the temporary server logs are removed after a passed run`() {
        runWithClients(command(options()))

        assertFalse(Files.exists(logDirectories.single()))
    }

    @Test
    fun `the temporary server logs are kept and named after a failed run`() {
        consoleStatus = ConsoleStatus.FAILED

        runWithClients(command(options()))

        assertTrue(Files.exists(logDirectories.single().resolve("console.log")))
        assertTrue(stderr.toString().contains("blockwright: server log: ${logDirectories.single()}"), stderr.toString())
    }

    @Test
    fun `with a report directory the server logs go into its server directory and stay`() {
        val reports = dir.resolve("reports")

        runWithClients(command(options(reportDir = reports)))

        assertEquals(reports.resolve("server"), logDirectories.single())
        assertTrue(Files.exists(reports.resolve("server").resolve("console.log")))
    }
}
