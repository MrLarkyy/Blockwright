package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.session.Images
import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

class ScenarioScreenshotTest {
    @TempDir lateinit var clientFiles: Path
    @TempDir lateinit var artefacts: Path
    private val harness by lazy { SessionHarness(screenshotRoot = clientFiles) }

    @AfterEach
    fun stop() = harness.close()

    /** Runs the steps on a `snapshot` client whose agent answers every screenshot with [answer], given its own directory. */
    private fun run(vararg steps: ScenarioStep, answer: (Screenshot, Path) -> ControlMessage): ScenarioResult = runBlocking {
        val scenario = Scenario(
            0, "t", ScenarioTarget("127.0.0.1", 25565),
            ScenarioClient(identity = ScenarioIdentity("offline", name = "bot_1"), profile = "snapshot"),
            30, ScenarioDetectors(false), steps.toList(),
        )
        val result = async(Dispatchers.Default) { ScenarioRunner(harness.service, harness.bus).run(scenario, artefacts = artefacts) }
        play(harness.spawner.next(), "bot_1", answer)
        result.await()
    }

    /** Joins [client] as [player] and answers its screenshot requests on a thread of its own. */
    private fun play(client: FakeClient, player: String, answer: (Screenshot, Path) -> ControlMessage) {
        val agent = client.connect()
        agent.send(Joined(player))
        Thread {
            runCatching {
                while (true) {
                    val request = agent.next() as? AgentRequest ?: continue
                    agent.send(answer(request as Screenshot, client.screenshotDir!!))
                }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun taken(request: Screenshot, directory: Path, png: ByteArray = Images.png(request.width, request.height)): ControlMessage {
        Files.createDirectories(directory)
        Files.write(directory.resolve("${request.id}.png"), png)
        return ScreenshotTaken(request.id, request.width, request.height, png.size.toLong(), 1, 1, true)
    }

    private fun refused(request: Screenshot) = ErrorMessage(ErrorCode.NOT_IN_WORLD, "no world", request.id)

    @Test
    fun `a screenshot step writes the named file and the result lists it`() {
        val png = Images.png(64, 48)

        val result = run(ScreenshotStep("lobby", 64, 48)) { request, directory -> taken(request, directory, png) }

        assertEquals(ResultStatus.PASSED, result.status, result.toString())
        assertEquals(listOf(ScenarioImage(0, "lobby", "images/lobby.png", 64, 48, true)), result.images)
        assertArrayEquals(png, Files.readAllBytes(artefacts.resolve("images/lobby.png")))
    }

    @Test
    fun `an image of a scenario with clients names the client that took it`() {
        val scenario = ScenarioLoader.load(
            ("scenario: 0\nname: t\nserver: {host: 127.0.0.1, port: 25565}\nclients:\n" +
                "  alice: {profile: snapshot, identity: {type: offline, name: alice_1}}\n" +
                "  bob: {profile: snapshot, identity: {type: offline, name: bob_1}}\nsteps:\n" +
                "  - {client: bob, screenshot: {name: first, width: 16, height: 16}}\n" +
                "  - {sync: {}}\n" +
                "  - {client: alice, screenshot: {name: second, width: 16, height: 16}}\n").toByteArray(),
        )

        val result = runBlocking {
            val running = async(Dispatchers.Default) { ScenarioRunner(harness.service, harness.bus).run(scenario, artefacts = artefacts) }
            listOf("alice_1", "bob_1").forEach { player ->
                play(harness.spawner.next(player), player) { request, directory -> taken(request, directory) }
            }
            running.await()
        }

        assertEquals(listOf("first" to "bob", "second" to "alice"), result.images.map { it.name to it.client })
    }

    @Test
    fun `a refused capture fails the step and leaves no file`() {
        val result = run(ScreenshotStep("lobby", 64, 48)) { request, _ -> refused(request) }

        assertEquals(ResultStatus.FAILED, result.steps.single().status, result.toString())
        assertEquals(emptyList<ScenarioImage>(), result.images)
        assertEquals(emptyList<Path>(), artefacts.listDirectoryEntries())
    }

    @Test
    fun `an image taken before a later failure stays listed`() {
        val result = run(ScreenshotStep("first", 64, 48), ScreenshotStep("second", 32, 24)) { request, directory ->
            if (request.width == 64) taken(request, directory) else refused(request)
        }

        assertEquals(ResultStatus.FAILED, result.status, result.toString())
        assertEquals(listOf("images/first.png"), result.images.map { it.file })
    }

    private fun yaml(client: String, vararg steps: String) =
        "scenario: 0\nname: t\nserver: {host: 127.0.0.1, port: 25565}\n$client\nsteps:\n" + steps.joinToString("") { "  - screenshot: $it\n" }

    private fun problemPaths(text: String) =
        assertThrows<ScenarioInvalidException> { ScenarioLoader.load(text.toByteArray()) }.problems.map { it.path }

    @ParameterizedTest
    @MethodSource("otherProfiles")
    fun `a screenshot outside the snapshot profile is refused`(client: String) {
        assertEquals(listOf("/steps/0/screenshot"), problemPaths(yaml(client, "{name: lobby}")))
    }

    @ParameterizedTest
    @MethodSource("unsafeSteps")
    fun `an unsafe or repeated name and a size out of range are refused`(steps: List<String>, path: String) {
        val refused = problemPaths(yaml(SNAPSHOT_CLIENT, *steps.toTypedArray()))

        assertTrue(path in refused, "no problem at $path in $refused")
    }

    @ParameterizedTest
    @MethodSource("limitSteps")
    fun `a name and a size at their limits are accepted`(step: String) {
        assertDoesNotThrow { ScenarioLoader.load(yaml(SNAPSHOT_CLIENT, step).toByteArray()) }
    }

    private companion object {
        const val SNAPSHOT_CLIENT = "client: {profile: snapshot}"

        @JvmStatic
        fun otherProfiles() = listOf("client: {profile: logic}", "client: {profile: reference}", "")

        @JvmStatic
        fun unsafeSteps(): List<org.junit.jupiter.params.provider.Arguments> {
            fun row(path: String, vararg steps: String) = org.junit.jupiter.params.provider.Arguments.of(steps.toList(), path)
            val name = "/steps/0/screenshot/name"
            return listOf(
                row(name, "{name: ../a}"),
                row(name, "{name: a/b}"),
                row(name, "{name: a.b}"),
                row(name, "{name: ''}"),
                row(name, "{name: ${"a".repeat(65)}}"),
                row(name, "{name: NUL}"),
                row(name, "{name: \"lobby\\n\"}"),
                row("/steps/1/screenshot/name", "{name: Lobby}", "{name: lobby}"),
                row("/steps/0/screenshot/width", "{name: a, width: 15}"),
                row("/steps/0/screenshot/width", "{name: a, width: 3841}"),
                row("/steps/0/screenshot/height", "{name: a, height: 15}"),
                row("/steps/0/screenshot/height", "{name: a, height: 2161}"),
            )
        }

        @JvmStatic
        fun limitSteps() = listOf("{name: ${"a".repeat(64)}}", "{name: a, width: 16, height: 16}", "{name: a, width: 3840, height: 2160}")
    }
}
