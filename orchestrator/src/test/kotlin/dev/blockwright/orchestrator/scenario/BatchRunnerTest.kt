package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.Joined
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BatchRunnerTest {
    private val harness = SessionHarness()
    private val runner = ScenarioRunner(harness.service, harness.bus)
    private val stopGate = CountDownLatch(1)

    @AfterEach
    fun stop() {
        stopGate.countDown()
        harness.close()
    }

    private fun case(name: String, player: String? = null, server: ScenarioTarget? = ScenarioTarget("127.0.0.1", 25565)) = ScenarioCase(
        Scenario(
            0, name, server,
            ScenarioClient(identity = ScenarioIdentity("offline", name = player, pool = "bot".takeIf { player == null })),
            30, ScenarioDetectors(false), listOf(CommandStep("go", expect = CommandStatus.OK)),
        ),
    )

    private fun batch(repeat: Int = 1, untilFailure: Boolean = false, parallel: Int = 1, maxClients: Int = 4) =
        BatchRunner(runner, BatchOptions(100_000, repeat, untilFailure, parallel, maxClients))

    private fun ok(request: AgentRequest): AgentReply = CommandResult(request.id, CommandStatus.OK)

    private fun denied(request: AgentRequest): AgentReply = CommandResult(request.id, CommandStatus.NO_PERMISSION)

    /** Plays the agent of the next client, answering its command with [answer]. */
    private fun play(answer: (AgentRequest) -> AgentReply = ::ok): FakeClient =
        ScriptedAgent.join(harness.spawner, "bot") { request, _ -> if (request is Command) answer(request) else Done(request.id) }.client

    private fun join(client: FakeClient, username: String = "bot", answer: (AgentRequest) -> AgentReply? = ::ok) {
        val agent = client.connect()
        agent.send(Joined(username))
        Thread { runCatching { while (true) (agent.next() as? AgentRequest)?.let { answer(it)?.let(agent::send) } } }
            .apply { isDaemon = true }
            .start()
    }

    private suspend fun assertStillRunning(running: Deferred<BatchResult?>) = assertNull(withTimeoutOrNull(500) { running.await() })

    @Test
    fun `a test that fails in one of three runs is unstable with its rate`() = runBlocking<Unit> {
        val running = async(Dispatchers.Default) { batch(repeat = 3).run(listOf(case("t"))) }
        play()
        play(::denied)
        play()

        val result = running.await()!!
        val test = result.tests.single()
        assertEquals(TestVerdict.UNSTABLE, test.verdict)
        assertEquals(1.0 / 3, test.failureRate, 1e-9)
        assertEquals(listOf(ResultStatus.PASSED, ResultStatus.FAILED, ResultStatus.PASSED), test.entries.map { it.status })
        assertEquals(BatchResult.Outcome.UNSTABLE, result.outcome)
    }

    @Test
    fun `a test that never passes is failing`() = runBlocking<Unit> {
        val running = async(Dispatchers.Default) { batch(repeat = 2).run(listOf(case("t"))) }
        play(::denied)
        play(::denied)

        val result = running.await()!!
        assertEquals(TestVerdict.FAILING, result.tests.single().verdict)
        assertEquals(BatchResult.Outcome.FAILING, result.outcome)
    }

    @Test
    fun `until failure ends the runs of the test that failed and not of the others`() = runBlocking<Unit> {
        val running = async(Dispatchers.Default) { batch(repeat = 3, untilFailure = true).run(listOf(case("a"), case("b"))) }
        play()
        play(::denied)
        play()
        play()
        play()

        assertEquals(listOf(2, 3), running.await()!!.tests.map { it.entries.size })
    }

    @Test
    fun `the next run waits until the client of the previous one has stopped`() = runBlocking<Unit> {
        harness.spawner.stopGate = stopGate
        val running = async(Dispatchers.Default) { batch(repeat = 2).run(listOf(case("t"))) }
        play().stopEntered.get(10, TimeUnit.SECONDS)

        assertStillRunning(running)
        assertEquals(1, harness.spawner.requests.size)
        stopGate.countDown()
        play()
        assertEquals(TestVerdict.STABLE, running.await()!!.tests.single().verdict)
    }

    @Test
    fun `no more clients live at once than the limit`() = runBlocking<Unit> {
        val running = async(Dispatchers.Default) { batch(repeat = 3, parallel = 3, maxClients = 2).run(listOf(case("t"))) }
        val first = harness.spawner.next()
        val second = harness.spawner.next()

        assertStillRunning(running)
        assertEquals(2, harness.spawner.requests.size)
        join(first)
        join(second)
        play()
        assertEquals(3, running.await()!!.tests.single().passed)
    }

    @Test
    fun `a run waiting for a taken name lets a later test start`() = runBlocking<Unit> {
        val cases = listOf(case("a", player = "steve"), case("b", player = "steve"), case("c"))
        val running = async(Dispatchers.Default) { batch(parallel = 2).run(cases) }
        val first = harness.spawner.next()
        val second = harness.spawner.next()

        assertEquals(setOf("steve", "bot1"), setOf(first.username, second.username))
        join(first)
        join(second)
        play()
        assertEquals(BatchResult.Outcome.STABLE, running.await()!!.outcome)
    }

    @Test
    fun `a stopped batch starts no further run and gives no result`() = runBlocking<Unit> {
        val batch = batch(repeat = 3)
        val running = async(Dispatchers.Default) { batch.run(listOf(case("t"))) }
        val client = harness.spawner.next()
        batch.stop()
        join(client)

        assertNull(running.await())
        assertEquals(1, harness.spawner.requests.size)
    }

    @Test
    fun `a stopped batch leaves no directory for the run it interrupted`(@TempDir reports: Path) = runBlocking<Unit> {
        val batch = BatchRunner(runner, BatchOptions(100_000, reportDir = reports))
        val running = async(Dispatchers.Default) { batch.run(listOf(case("t"))) }
        val client = harness.spawner.next()
        batch.stop()
        join(client, answer = ::denied)

        assertNull(running.await())
        assertFalse(reports.resolve("runs").exists())
    }

    @Test
    fun `the message of a failed run is that of the failing client, not of the one it stopped`() = runBlocking<Unit> {
        val scenario = ScenarioLoader.load(
            """
            scenario: 0
            name: two
            server: {host: 127.0.0.1, port: 25565}
            clients: {alice: {identity: {type: offline, name: Alice1}}, bob: {identity: {type: offline, name: Bobby1}}}
            steps:
              - {client: bob, chat: {message: b}}
              - {client: alice, command: {command: x, expect: ok}}
            """.trimIndent().toByteArray(),
        )
        val bobAsked = CountDownLatch(1)
        val running = async(Dispatchers.Default) { batch().run(listOf(ScenarioCase(scenario))) }
        val alice = harness.spawner.next("Alice1")
        val bob = harness.spawner.next("Bobby1")
        join(bob, "Bobby1") {
            bobAsked.countDown()
            null
        }
        join(alice, "Alice1") {
            bobAsked.await(5, TimeUnit.SECONDS)
            denied(it)
        }

        val entry = running.await()!!.tests.single().entries.single()
        assertEquals(ResultStatus.FAILED, entry.status)
        assertTrue("NO_PERMISSION" in entry.message.orEmpty(), entry.message)
    }

    @Test
    fun `only the run that did not pass leaves its reports behind`(@TempDir reports: Path) = runBlocking<Unit> {
        val batch = BatchRunner(runner, BatchOptions(100_000, repeat = 2, reportDir = reports))
        val running = async(Dispatchers.Default) { batch.run(listOf(case("t"))) }
        play()
        play(::denied)

        val entries = running.await()!!.tests.single().entries
        assertEquals(listOf(null, reports.resolve("runs/t01-t-r002")), entries.map { it.evidence })
        assertEquals(listOf("t01-t-r002"), reports.resolve("runs").listDirectoryEntries().map { it.name })
        assertEquals(true, reports.resolve("runs/t01-t-r002/result.json").exists())
    }

    @Test
    fun `failed runs of a batch without a report directory keep separate logs`(@TempDir logs: Path) = runBlocking<Unit> {
        val batch = BatchRunner(runner, BatchOptions(100_000, repeat = 2), logs = ClientLogStore { logs })
        val running = async(Dispatchers.Default) { batch.run(listOf(case("t"))) }
        listOf("first run\n", "second run\n").forEach { text ->
            val client = harness.spawner.next()
            client.console = text
            client.connect().send(Disconnected("no"))
        }

        val kept = running.await()!!.tests.single().entries.flatMap { it.logs }
        val expected = listOf(logs.resolve("t01-t-r001-client.log"), logs.resolve("t01-t-r002-client.log"))
        assertEquals(expected, kept.map { it.file })
        assertEquals(listOf("first run\n", "second run\n"), expected.map { it.readText() })
    }

    @Test
    fun `evidence that cannot be written is an error that names no path`(@TempDir reports: Path) = runBlocking<Unit> {
        reports.resolve("runs").writeText("in the way")
        val batch = BatchRunner(runner, BatchOptions(100_000, reportDir = reports))
        val running = async(Dispatchers.Default) { batch.run(listOf(case("t"))) }
        play(::denied)

        val entry = running.await()!!.tests.single().entries.single()
        assertEquals(ResultStatus.ERROR, entry.status)
        assertFalse(reports.toString() in entry.message!!)
    }

    @Test
    fun `a run that throws is an error and the others still complete`() = runBlocking<Unit> {
        val running = async(Dispatchers.Default) { batch().run(listOf(case("broken", server = null), case("t"))) }
        play()

        val result = running.await()!!
        assertEquals(listOf(ResultStatus.ERROR, ResultStatus.PASSED), result.tests.map { it.entries.single().status })
        assertEquals("the scenario names no server and none was given", result.tests.first().entries.single().message)
        assertEquals(BatchResult.Outcome.ERROR, result.outcome)
    }
}
