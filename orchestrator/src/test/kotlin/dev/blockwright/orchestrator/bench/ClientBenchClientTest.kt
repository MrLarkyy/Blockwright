package dev.blockwright.orchestrator.bench

import dev.blockwright.orchestrator.control.AgentChannel
import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.protocol.Decoded
import dev.blockwright.protocol.ProtocolCodec
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class ClientBenchClientTest {
    private val waits = mutableListOf<Duration>()
    private var stops = 0
    private val client = ClientBenchClient(ProcessHandle.current().pid(), { waits += it }, { stops++ })

    // The client registers its pid with the reaper; closing untracks it so the hook never touches this JVM.
    @AfterEach
    fun close() = client.close()

    @Test
    fun readyMeansJoined() {
        client.awaitReady(90.seconds)
        assertEquals(listOf(90.seconds), waits)
    }

    @Test
    fun closeStopsTheClientOnce() {
        client.close()
        client.close()
        assertEquals(1, stops)
    }

    @Test
    fun withoutAScreenshotterThereIsNoScreenshotAndNoLoad() {
        assertFalse(client.supportsLoad)
        assertThrows<BenchException> { client.screenshot(1.seconds) }
        assertThrows<BenchException> { client.startLoad() }
        client.stopLoad()
    }

    /** An agent that answers every screenshot request by writing the file `png(id)` and replying, or with an error. */
    private inner class FakeAgent(private val directory: Path, private val refuse: Boolean = false) : AgentChannel {
        lateinit var link: AgentLink
        val ids = mutableListOf<Long>()

        override fun send(text: String) {
            val request = (ProtocolCodec.decode(text) as Decoded.Message).message as Screenshot
            ids += request.id
            if (refuse) return link.receive(ProtocolCodec.encode(ErrorMessage(ErrorCode.UNSUPPORTED, "no", request.id)))
            val bytes = png(request.id)
            Files.createDirectories(directory)
            Files.write(directory.resolve("${request.id}.png"), bytes)
            link.receive(ProtocolCodec.encode(ScreenshotTaken(request.id, request.width, request.height, bytes.size.toLong(), 1, 1, true)))
        }

        override fun close(code: Int, reason: String) = Unit
    }

    private fun png(id: Long) = byteArrayOf(0x50, id.toByte(), 3)

    private fun snapshotClient(agent: FakeAgent, artefacts: Path): ClientBenchClient {
        agent.link = AgentLink(Hello(ProtocolVersion.CURRENT, "1.0", "26.3", "snapshot"), agent)
        val screenshotter = BenchScreenshotter(CompletableFuture.completedFuture(agent.link), shots, artefacts)
        return ClientBenchClient(ProcessHandle.current().pid(), {}, {}, screenshotter)
    }

    @TempDir lateinit var shots: Path

    @Test
    fun aSnapshotClientTakesScreenshotsOverTheLinkAndKeepsTheFirstAndLastImage(@TempDir artefacts: Path) {
        val agent = FakeAgent(shots)
        val snapshot = snapshotClient(agent, artefacts.resolve("artefacts"))
        repeat(3) { snapshot.screenshot(5.seconds) }
        assertEquals(listOf(1L, 2L, 3L), agent.ids)
        assertArrayEquals(png(1), Files.readAllBytes(artefacts.resolve("artefacts").resolve(BenchScreenshotter.FIRST)))
        assertArrayEquals(png(3), Files.readAllBytes(artefacts.resolve("artefacts").resolve(BenchScreenshotter.LAST)))
        assertTrue(Files.list(shots).use { it.count() } == 0L, "the agent files must be deleted")
        snapshot.close()
    }

    @Test
    fun aRefusedScreenshotIsABenchFailureAndLeavesNoFile(@TempDir artefacts: Path) {
        val snapshot = snapshotClient(FakeAgent(shots, refuse = true), artefacts)
        assertThrows<BenchException> { snapshot.screenshot(5.seconds) }
        snapshot.close()
    }

    @Test
    fun aFileOfTheWrongSizeIsABenchFailureAndIsDeleted(@TempDir artefacts: Path) {
        val agent = object : AgentChannel {
            lateinit var link: AgentLink
            override fun send(text: String) {
                val request = (ProtocolCodec.decode(text) as Decoded.Message).message as Screenshot
                Files.write(shots.resolve("${request.id}.png"), byteArrayOf(1, 2, 3))
                link.receive(ProtocolCodec.encode(ScreenshotTaken(request.id, 16, 16, 99, 1, 1, true)))
            }
            override fun close(code: Int, reason: String) = Unit
        }
        agent.link = AgentLink(Hello(ProtocolVersion.CURRENT, "1.0", "26.3", "snapshot"), agent)
        val snapshot = ClientBenchClient(ProcessHandle.current().pid(), {}, {}, BenchScreenshotter(CompletableFuture.completedFuture(agent.link), shots, artefacts))
        assertThrows<BenchException> { snapshot.screenshot(5.seconds) }
        assertTrue(Files.list(shots).use { it.count() } == 0L)
        assertFalse(Files.exists(artefacts.resolve(BenchScreenshotter.FIRST)))
        snapshot.close()
    }

    @Test
    fun aLinkThatNeverArrivesIsABenchFailure(@TempDir artefacts: Path) {
        val snapshot = ClientBenchClient(ProcessHandle.current().pid(), {}, {}, BenchScreenshotter(CompletableFuture(), shots, artefacts))
        assertThrows<BenchException> { snapshot.screenshot(1.seconds) }
        snapshot.close()
    }

    @Test
    fun aFailedJoinReachesTheRunner() {
        val failing = ClientBenchClient(ProcessHandle.current().pid(), { throw IllegalStateException("refused") }, {})
        assertThrows<IllegalStateException> { failing.awaitReady(1.seconds) }
        failing.close()
    }
}
