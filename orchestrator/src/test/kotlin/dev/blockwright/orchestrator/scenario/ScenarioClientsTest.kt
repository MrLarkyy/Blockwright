package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.orchestrator.session.SessionState
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import dev.blockwright.protocol.message.SystemMessage
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A run with named clients: the fake of each one answers on its own thread, so latches can order what they do. */
class ScenarioClientsTest {
    private var harness = SessionHarness()

    private val stopGate = CountDownLatch(1)

    @AfterEach
    fun stop() {
        stopGate.countDown()
        harness.close()
    }

    private fun scenario(vararg steps: String, head: String = TWO_CLIENTS, timeout: Int = 30) = ScenarioLoader.load(
        ("scenario: 0\nname: t\nserver: {host: 127.0.0.1, port: 25565}\ntimeoutSeconds: $timeout\n$head\nsteps:\n" +
            steps.joinToString("") { "  - $it\n" }).toByteArray(),
        ScenarioLoadOptions(managedServer = true),
    )

    /**
     * Runs [scenario] while this test plays the agents of [players]; [join] are the ones that join. [answer] gets the
     * player a request is for, and [during] the clients by player once all have joined.
     */
    private fun run(
        scenario: Scenario,
        players: List<String> = listOf(ALICE, BOB),
        join: List<String> = players,
        detectors: () -> List<Detector> = { listOf(LoadingScreenDetector()) },
        during: (Map<String, FakeClient>) -> Unit = {},
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        answer: (String, AgentRequest, TestAgentClient) -> AgentReply? = { _, request, _ -> Done(request.id) },
    ): ScenarioResult = runBlocking {
        val running = async(Dispatchers.Default) {
            withContext(dispatcher) { ScenarioRunner(harness.service, harness.bus, detectors).run(scenario) }
        }
        val clients = players.associateWith { harness.spawner.next(it) }
        clients.forEach { (player, client) ->
            val agent = client.connect()
            if (player in join) agent.send(Joined(player))
            Thread {
                runCatching {
                    while (true) (agent.next() as? AgentRequest)?.let { request -> answer(player, request, agent)?.let(agent::send) }
                }
            }.apply { isDaemon = true }.start()
        }
        during(clients)
        running.await()
    }

    private fun CountDownLatch.arrived(seconds: Long = 5) = await(seconds, TimeUnit.SECONDS)

    private fun states() = harness.service.list().map { it.state }

    private fun login(agent: TestAgentClient) = agent.send(LevelLoading(LevelTrigger.LOGIN, "minecraft:overworld"))

    @Test
    fun `clients that do not stop share one wait for their logs`(@TempDir logs: Path) {
        harness.spawner.stopGate = stopGate
        harness.spawner.console = "hanging\n"
        val runner = ScenarioRunner(harness.service, harness.bus, logStopWait = 4.seconds)
        val hanging = scenario("{client: alice, chat: {message: a}}", timeout = 1)

        // One wait of 4 s after the 1 s timeout; a wait per client would take at least 9 s.
        val result = runBlocking { withTimeoutOrNull(8.seconds) { runner.run(hanging, logs = ClientLogStore { logs }) } }

        assertEquals(listOf("alice", "bob"), result?.logs?.map { it.client })
    }

    @Test
    fun `steps of two clients overlap`() {
        val bobAsked = CountDownLatch(1)
        var overlapped = false

        val result = run(scenario("{client: alice, chat: {message: a}}", "{client: bob, chat: {message: b}}")) { player, request, _ ->
            if (player == ALICE) overlapped = bobAsked.arrived() else bobAsked.countDown()
            Done(request.id)
        }

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertTrue(overlapped, "bob's request did not arrive while alice's step was running")
    }

    @Test
    fun `no client passes a sync before all have arrived`() {
        val bobPassed = CountDownLatch(1)
        val order = CopyOnWriteArrayList<String>()

        val result = run(scenario("{client: alice, chat: {message: a}}", "{sync: {}}", "{client: bob, chat: {message: b}}")) { player, request, _ ->
            if (player == ALICE) {
                // Bounded wait for something that must not happen: bob's step while alice has not arrived.
                bobPassed.arrived(1)
                order += "alice answered"
            } else {
                order += "bob asked"
                bobPassed.countDown()
            }
            Done(request.id)
        }

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertEquals(listOf("alice answered", "bob asked"), order)
    }

    @Test
    fun `wait_for after a sync sees an event from before an earlier step of the segment`() {
        val logged = CountDownLatch(1)
        // Sees "after" only once "seen" is in the client's event log.
        val marker = object : Detector {
            override val name = "marker"

            override fun observe(event: ApiEvent): Finding? {
                if (event.message == "after") logged.countDown()
                return null
            }
        }
        val scenario = scenario(
            "{client: alice, chat: {message: first}}",
            "{client: alice, chat: {message: second}}",
            "{sync: {}}",
            "{client: alice, wait_for: {event: system_message, where: {message: seen}, timeoutSeconds: 2}}",
        )

        val result = run(scenario, detectors = { listOf(marker) }) { _, request, agent ->
            if ((request as Chat).message == "first") {
                agent.send(SystemMessage("seen"))
                agent.send(SystemMessage("after"))
                logged.arrived()
            }
            Done(request.id)
        }

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
    }

    @Test
    fun `a failing step names its client and stops the other`() {
        val bobAsked = CountDownLatch(1)

        val result = run(scenario("{client: alice, command: {command: x, expect: ok}}", "{client: bob, chat: {message: b}}")) { player, request, _ ->
            if (player == BOB) {
                bobAsked.countDown()
                null
            } else {
                bobAsked.arrived()
                CommandResult((request as Command).id, CommandStatus.NO_PERMISSION)
            }
        }

        assertEquals(ResultStatus.FAILED, result.status, result.toString())
        assertEquals(listOf("alice" to ResultStatus.FAILED, "bob" to ResultStatus.SKIPPED), result.steps.map { it.client to it.status })
        assertTrue("client alice" in result.steps[1].message.orEmpty(), result.steps[1].message)
    }

    @Test
    fun `a step that cannot be judged names its client in the error`() {
        val result = run(scenario("{client: bob, console: {command: list}}"))

        assertEquals("client bob: step 0 (console): no managed server", result.error)
        assertEquals(listOf("alice" to ResultStatus.PASSED, "bob" to ResultStatus.ERROR), result.clients?.map { it.name to it.status })
    }

    @Test
    fun `a crash of one client names it and ends all sessions`() {
        val asked = CountDownLatch(2)

        val result = run(
            scenario("{client: alice, chat: {message: a}}", "{client: bob, chat: {message: b}}"),
            during = { clients ->
                asked.arrived()
                clients.getValue(BOB).exited.complete(137)
            },
        ) { _, _, _ ->
            asked.countDown()
            null
        }

        assertTrue(result.error.orEmpty().startsWith("client bob:"), result.error)
        assertEquals("stopped: client bob was lost", result.steps[0].message)
        assertEquals(listOf("alice" to ResultStatus.PASSED, "bob" to ResultStatus.ERROR), result.clients?.map { it.name to it.status })
        assertEquals(listOf(SessionState.ENDED, SessionState.ENDED), states())
    }

    @Test
    fun `a client that never joins is the one in error`() {
        // Long enough for bob to be ready on a loaded machine; the run lasts this long because alice never joins.
        val result = run(scenario("{client: bob, chat: {message: b}}", timeout = 10), join = listOf(BOB))

        assertEquals(listOf("alice" to ResultStatus.ERROR, "bob" to ResultStatus.PASSED), result.clients?.map { it.name to it.status })
    }

    @Test
    fun `a step that fails without suspending keeps a client launched after it from starting`() {
        // Runs a launched coroutine at once, so alice has failed before bob is launched.
        val inline = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
        }
        val asked = CopyOnWriteArrayList<String>()

        val result = run(scenario("{client: alice, console: {command: list}}", "{client: bob, chat: {message: b}}"), dispatcher = inline) { player, request, _ ->
            asked += player
            Done(request.id)
        }

        assertEquals(listOf(ResultStatus.ERROR, ResultStatus.SKIPPED), result.steps.map { it.status })
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `a client that cannot be created ends the ones before it`() {
        harness.close()
        harness = SessionHarness(PoolConfig(maxClients = 1))

        val result = runBlocking { ScenarioRunner(harness.service, harness.bus).run(scenario("{client: alice, chat: {message: a}}")) }

        assertTrue(result.error.orEmpty().startsWith("no session for client bob:"), result.error)
        assertEquals(listOf("alice" to ResultStatus.ERROR, "bob" to ResultStatus.ERROR), result.clients?.map { it.name to it.status })
        // No step ran, so a listed detector would be reported as passed by JUnit.
        assertEquals(listOf(emptyList<String>(), emptyList()), result.clients?.map { it.detectors })
        assertEquals(emptyList<String>(), result.detectors)
        assertEquals(listOf(SessionState.ENDED), states())
    }

    @Test
    fun `a reconnect of one client is a finding of that client only`() {
        val result = run(scenario("{client: alice, chat: {message: a}}", "{client: bob, chat: {message: b}}")) { player, request, agent ->
            if (player == BOB) {
                login(agent)
                login(agent)
            }
            Done(request.id)
        }

        assertEquals(listOf("bob"), result.findings.map { it.client })
        assertEquals(listOf("alice" to ResultStatus.PASSED, "bob" to ResultStatus.FAILED), result.clients?.map { it.name to it.status })
    }

    @Test
    fun `a named player placeholder reaches the step's client as the other player's name`() {
        val received = CopyOnWriteArrayList<Pair<String, String>>()

        run(scenario("{client: alice, chat: {message: \"tp \${player.bob}\"}}")) { player, request, _ ->
            received += player to (request as Chat).message
            Done(request.id)
        }

        assertEquals(listOf(ALICE to "tp $BOB"), received)
    }

    @Test
    fun `the report of a single client has no client keys`() {
        val single = scenario("{chat: {message: a}}", head = "client: {identity: {type: offline, name: $ALICE}}")

        val result = run(single, players = listOf(ALICE)) { _, request, agent ->
            login(agent)
            login(agent)
            Done(request.id)
        }

        val report = Json.parseToJsonElement(ScenarioReports.json(result)).jsonObject
        assertFalse("clients" in report, report.toString())
        assertFalse("client" in report.getValue("steps").jsonArray.single().jsonObject, report.toString())
        assertFalse("client" in report.getValue("findings").jsonArray.single().jsonObject, report.toString())
    }

    private companion object {
        const val ALICE = "Alice1"
        const val BOB = "Bobby1"
        const val TWO_CLIENTS = "clients: {alice: {identity: {type: offline, name: $ALICE}}, bob: {identity: {type: offline, name: $BOB}}}"
    }
}
