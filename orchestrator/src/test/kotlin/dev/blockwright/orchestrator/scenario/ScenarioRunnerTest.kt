package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.session.EndReason
import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.orchestrator.session.SessionState
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LevelLoading
import dev.blockwright.protocol.message.LevelTrigger
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.serverrunner.ConsoleResult
import dev.blockwright.serverrunner.ConsoleStatus
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ScenarioRunnerTest {
    private val harness = SessionHarness()
    private val runner = ScenarioRunner(harness.service, harness.bus)

    private val stopGate = CountDownLatch(1)
    private val startGate = CountDownLatch(1)

    @AfterEach
    fun stop() {
        startGate.countDown()
        stopGate.countDown()
        harness.close()
    }

    @Test
    fun `a run that awaits the stop returns only once its client has stopped`() {
        harness.spawner.stopGate = stopGate
        runBlocking {
            val running = async(Dispatchers.Default) { runner.run(scenario(ChatStep("x")), awaitStop = true) }
            val played = ScriptedAgent.join(harness.spawner, "bot_1") { request, _ -> Done(request.id) }
            played.client.stopEntered.get(10, TimeUnit.SECONDS)

            assertNull(withTimeoutOrNull(500) { running.await() })
            stopGate.countDown()
            assertEquals(ResultStatus.PASSED, running.await().status)
        }
    }

    @Test
    fun `cancelling a run while its client stops does not cancel the stop the pool waits for`() {
        harness.spawner.stopGate = stopGate
        runBlocking {
            val running = async(Dispatchers.Default) { runner.run(scenario(ChatStep("x")), awaitStop = true) }
            val played = ScriptedAgent.join(harness.spawner, "bot_1") { request, _ -> Done(request.id) }
            played.client.stopEntered.get(10, TimeUnit.SECONDS)
            withTimeoutOrNull(500) { running.await() }
            running.cancelAndJoin()
        }

        assertFalse(harness.service.list().single().client!!.stopped.isCancelled)
    }

    @Test
    fun `a client refused before joining leaves its log, complete only after the stop`(@TempDir logs: Path) {
        harness.spawner.stopGate = stopGate
        harness.spawner.console = "refused by the server\n"
        runBlocking {
            val running = async(Dispatchers.Default) { runner.run(scenario(ChatStep("x")), logs = ClientLogStore { logs }) }
            val client = harness.spawner.next()
            client.connect().send(Disconnected("not whitelisted"))
            client.stopEntered.get(10, TimeUnit.SECONDS)

            assertNull(withTimeoutOrNull(500) { running.await() })
            assertFalse(logs.resolve("client.log").exists())
            stopGate.countDown()
            assertEquals(listOf(KeptLog(null, logs.resolve("client.log"))), running.await().logs)
        }
        assertEquals("refused by the server\n", logs.resolve("client.log").readText())
    }

    @Test
    fun `a run whose client never joins within the timeout leaves its log`(@TempDir logs: Path) {
        harness.spawner.console = "still loading\n"

        val result = runBlocking { runner.run(scenario(ChatStep("x"), timeout = 1), logs = ClientLogStore { logs }) }

        assertEquals(ResultStatus.ERROR, result.status)
        assertEquals(listOf(KeptLog(null, logs.resolve("client.log"))), result.logs)
        assertEquals("still loading\n", logs.resolve("client.log").readText())
    }

    @Test
    fun `a run does not wait for the log of a client that is still being launched`(@TempDir logs: Path) {
        harness.spawner.gate = startGate

        val result = runBlocking {
            withTimeoutOrNull(15_000) { runner.run(scenario(ChatStep("x"), timeout = 1), logs = ClientLogStore { logs }) }
        }

        assertEquals(emptyList<KeptLog>(), result?.logs)
    }

    @Test
    fun `a passed run keeps no log and asks for no directory`() {
        harness.spawner.console = "all fine\n"
        val logs = ClientLogStore { fail("a passed run needs no log directory") }

        runBlocking {
            val running = async(Dispatchers.Default) { runner.run(scenario(ChatStep("x")), logs = logs) }
            ScriptedAgent.join(harness.spawner, "bot_1") { request, _ -> Done(request.id) }

            val result = running.await()
            assertEquals(ResultStatus.PASSED, result.status)
            assertEquals(emptyList<KeptLog>(), result.logs)
        }
    }

    private fun scenario(vararg steps: ScenarioStep, timeout: Int = 30, detectors: Boolean = true) = Scenario(
        0, "t", ScenarioTarget("127.0.0.1", 25565), ScenarioClient(identity = ScenarioIdentity("offline", name = "bot_1")),
        timeout, ScenarioDetectors(detectors), steps.toList(),
    )

    private fun answerDone(request: AgentRequest): AgentReply? = Done(request.id)

    /** Runs [scenario] while this test plays the agent: it joins (unless [join] is false) and answers requests with [answer]. */
    private fun run(
        scenario: Scenario,
        join: Boolean = true,
        server: ScenarioServer? = null,
        answer: (AgentRequest) -> AgentReply? = ::answerDone,
        during: (FakeClient, TestAgentClient) -> Unit = { _, _ -> },
    ): ScenarioResult = runBlocking {
        val result = async(Dispatchers.Default) { runner.run(scenario, server) }
        val client = harness.spawner.next()
        val agent = client.connect()
        if (join) agent.send(Joined("bot_1"))
        Thread {
            runCatching {
                while (true) (agent.next() as? AgentRequest)?.let { request -> answer(request)?.let(agent::send) }
            }
        }.apply { isDaemon = true }.start()
        during(client, agent)
        result.await()
    }

    private fun assertEnded(result: ScenarioResult) {
        assertNotNull(result.session)
        val session = harness.service.get(result.session!!)
        assertEquals(SessionState.ENDED, session.state)
    }

    private fun login(agent: TestAgentClient, dimension: String = OVERWORLD) = agent.send(LevelLoading(LevelTrigger.LOGIN, dimension))

    @Test
    fun `a run that holds passes and ends its session`() {
        val result = run(
            scenario(CommandStep("gamemode creative", expect = CommandStatus.OK), ChatStep("hi"), WaitStep(ticks = 1)),
            answer = { if (it is Command) CommandResult(it.id, CommandStatus.OK) else Done(it.id) },
        )

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertEquals(listOf(ResultStatus.PASSED, ResultStatus.PASSED, ResultStatus.PASSED), result.steps.map { it.status })
        assertEquals(listOf("command", "chat", "wait"), result.steps.map { it.kind })
        assertEquals("bot_1", result.player)
        assertEquals(listOf("loading_screen"), result.detectors)
        assertTrue(result.findings.isEmpty())
        assertEnded(result)
        assertEquals(EndReason.RELEASED, harness.service.get(result.session!!).endReason)
    }

    @Test
    fun `a reconnect during a step fails the run with the step of the finding`() {
        val result = run(scenario(WaitStep(seconds = 1)), during = { _, agent ->
            login(agent)
            Thread.sleep(300)
            login(agent)
        })

        assertEquals(ResultStatus.FAILED, result.status, result.toString())
        assertEquals(ResultStatus.PASSED, result.steps.single().status)
        val finding = result.findings.single()
        assertEquals("reconnect", finding.cause)
        assertEquals(0, finding.step)
        assertEquals(OVERWORLD, finding.dimension)
        assertEnded(result)
    }

    @Test
    fun `a reconnect published just before the last step ends is still a finding`() {
        repeat(10) {
            val result = runBlocking {
                val running = async(Dispatchers.Default) { runner.run(scenario(ChatStep("x"))) }
                ScriptedAgent.join(harness.spawner, "bot_1") { request, agent ->
                    login(agent)
                    login(agent)
                    Done(request.id)
                }
                running.await()
            }

            assertEquals(ResultStatus.FAILED, result.status, result.toString())
            assertEquals("reconnect", result.findings.single().cause)
        }
    }

    @Test
    fun `a dimension change and a join are not findings`() {
        val result = run(scenario(WaitStep(seconds = 1)), during = { _, agent ->
            login(agent)
            Thread.sleep(200)
            agent.send(LevelLoading(LevelTrigger.RESPAWN, NETHER, OVERWORLD, false))
        })

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertTrue(result.findings.isEmpty())
        assertEnded(result)
    }

    @Test
    fun `a loading screen is not judged when the detector is off`() {
        val result = run(scenario(WaitStep(seconds = 1), detectors = false), during = { _, agent ->
            login(agent)
            login(agent)
        })

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertTrue(result.detectors.isEmpty())
    }

    @Test
    fun `a command whose status differs fails, and the rest are skipped`() {
        val result = run(
            scenario(CommandStep("op me", expect = CommandStatus.OK), ChatStep("never"), WaitStep(ticks = 1)),
            answer = { if (it is Command) CommandResult(it.id, CommandStatus.NO_PERMISSION) else Done(it.id) },
        )

        assertEquals(ResultStatus.FAILED, result.status)
        assertEquals(listOf(ResultStatus.FAILED, ResultStatus.SKIPPED, ResultStatus.SKIPPED), result.steps.map { it.status })
        assertTrue(result.steps[0].message!!.contains("NO_PERMISSION"), result.steps[0].message)
        assertEnded(result)
    }

    @Test
    fun `a client that crashes mid-run ends the run in error`() {
        val result = run(scenario(WaitStep(seconds = 20), ChatStep("never")), during = { client, _ ->
            Thread.sleep(300)
            client.exited.complete(137)
        })

        assertEquals(ResultStatus.ERROR, result.status, result.toString())
        assertTrue(result.error!!.contains("client_crashed"), result.error)
        assertEquals(listOf(ResultStatus.ERROR, ResultStatus.SKIPPED), result.steps.map { it.status })
        assertEnded(result)
    }

    @Test
    fun `the overall timeout is an error and the session still ends`() {
        val result = run(scenario(WaitStep(seconds = 30), timeout = 1))

        assertEquals(ResultStatus.ERROR, result.status, result.toString())
        assertTrue(result.error!!.contains("did not finish within 1 s"), result.error)
        assertEquals(ResultStatus.ERROR, result.steps.single().status)
        assertEnded(result)
    }

    @Test
    fun `a client that never joins times out in error`() {
        val result = run(scenario(ChatStep("never"), timeout = 1), join = false)

        assertEquals(ResultStatus.ERROR, result.status, result.toString())
        assertEquals(listOf(ResultStatus.SKIPPED), result.steps.map { it.status })
        assertEnded(result)
    }

    @Test
    fun `an event published between the session being created and the subscription is still seen`() {
        val result = run(scenario(WaitForStep("session_started", timeoutSeconds = 5)))

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
    }

    @Test
    fun `wait_for sees an event that the step before it caused`() {
        val result = run(scenario(WaitStep(seconds = 1), WaitForStep("loading_screen", mapOf("cause" to "join"), 5)), during = { _, agent ->
            Thread.sleep(300)
            login(agent)
        })

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
    }

    @Test
    fun `wait_for fails when the event does not come`() {
        val result = run(scenario(WaitForStep("loading_screen", mapOf("cause" to "reconnect"), 1), ChatStep("never")))

        assertEquals(ResultStatus.FAILED, result.status)
        assertEquals(listOf(ResultStatus.FAILED, ResultStatus.SKIPPED), result.steps.map { it.status })
    }

    @Test
    fun `console and op steps go to the server with placeholders filled in`() {
        val server = RecordingServer()
        val result = run(scenario(ConsoleStep("say \${player} \${server.port}", "OK"), OpStep(), OpStep("\${player}")), server = server)

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertEquals(listOf("console say bot_1 25565", "op bot_1", "op bot_1"), server.calls)
    }

    @Test
    fun `a console status that differs fails and a missing server is an error`() {
        val failing = RecordingServer(ConsoleStatus.FAILED)
        assertEquals(ResultStatus.FAILED, run(scenario(ConsoleStep("x", "OK")), server = failing).status)
    }

    @Test
    fun `a console step without a managed server is an error`() {
        val result = run(scenario(ConsoleStep("x")))

        assertEquals(ResultStatus.ERROR, result.status, result.toString())
        assertEnded(result)
    }

    @Test
    fun `player and screen expectations compare with the client's answer`() {
        val answer = { request: AgentRequest ->
            when (request) {
                is GetPlayerState -> PlayerState(request.id, "bot_1", "u", 1.0, 64.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, true, 20.0, 20, "creative", NETHER)
                is GetCurrentScreen -> CurrentScreen(request.id, "LevelLoadingScreen")
                else -> Done(request.id)
            }
        }
        val holds = run(
            scenario(
                ExpectPlayerStep("creative", NETHER, NearPoint(0.0, 64.0, 0.0, 3.0)),
                ExpectScreenStep(screen = "net.minecraft.client.gui.screens.LevelLoadingScreen"),
            ),
            answer = answer,
        )
        assertEquals(ResultStatus.PASSED, holds.status, holds.toString())
    }

    @Test
    fun `an expectation that does not hold fails with what was seen`() {
        val answer = { request: AgentRequest ->
            if (request is GetPlayerState) PlayerState(request.id, "bot_1", "u", 50.0, 64.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, true, 20.0, 20, "survival", OVERWORLD)
            else Done(request.id)
        }
        val gameMode = run(scenario(ExpectPlayerStep(gameMode = "creative")), answer = answer)
        assertEquals(ResultStatus.FAILED, gameMode.status)
        assertTrue(gameMode.steps[0].message!!.contains("survival"), gameMode.steps[0].message)

        val near = run(scenario(ExpectPlayerStep(near = NearPoint(0.0, 64.0, 0.0, 3.0))), answer = answer)
        assertEquals(ResultStatus.FAILED, near.status)
    }

    @Test
    fun `a run without a server anywhere is refused`() {
        val noServer = scenario(WaitStep(ticks = 1)).copy(server = null)
        val failure = runCatching { runBlocking { runner.run(noServer) } }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException, failure.toString())
        assertTrue(harness.service.list().isEmpty())
    }

    private class RecordingServer(private val status: ConsoleStatus = ConsoleStatus.OK) : ScenarioServer {
        val calls = CopyOnWriteArrayList<String>()

        override fun console(command: String): ConsoleResult {
            calls += "console $command"
            return ConsoleResult(command, "", status, null, false)
        }

        override fun op(name: String): ConsoleResult {
            calls += "op $name"
            return ConsoleResult("op $name", "", status, null, false)
        }
    }

    private companion object {
        const val OVERWORLD = "minecraft:overworld"
        const val NETHER = "minecraft:the_nether"
    }
}
