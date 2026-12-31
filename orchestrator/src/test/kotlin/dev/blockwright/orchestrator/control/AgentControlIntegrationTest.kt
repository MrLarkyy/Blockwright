package dev.blockwright.orchestrator.control

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.ClientProcess
import dev.blockwright.launcher.launch.LaunchProfile
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.protocol.CloseCodes
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.StatusLines
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.GetLoadedChunks
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.Stopping
import dev.blockwright.protocol.message.Use
import dev.blockwright.protocol.message.VisibleEntities
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.floor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A real 26.3 client in the logic profile steered over the control channel against a real Paper server. Runs only in
 * `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class AgentControlIntegrationTest {
    private val policy = DownloadPolicy()
    private val ids = AtomicLong(1)

    private fun <T : ControlMessage> AgentLink.ask(request: (Long) -> AgentRequest, type: Class<T>, timeout: Duration = REPLY_TIMEOUT): T {
        val reply = request(request(ids.getAndIncrement()), timeout).get(timeout.inWholeSeconds, TimeUnit.SECONDS)
        return assertInstanceOf(type, reply, reply.toString())
    }

    private fun AgentLink.state(): PlayerState = ask(::GetPlayerState, PlayerState::class.java)

    private fun <T> eventually(what: String, probe: () -> T?): T {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < WAIT) {
            probe()?.let { return it }
            Thread.sleep(POLL_MILLIS)
        }
        error("timed out waiting for $what")
    }

    private fun joined(link: AgentLink): CompletableFuture<Joined> =
        CompletableFuture<Joined>().also { future -> link.onEvent { if (it is Joined) future.complete(it) } }

    private fun consoleIsClean(console: String) {
        assertFalse("Crash report" in console || "---- Minecraft Crash Report" in console, "crash in console.log")
        assertFalse(Regex("\\bException\\b|LinkageError|NoSuchMethodError|NoClassDefFoundError").containsMatchIn(console), "an exception or linkage error in console.log")
    }

    @Test
    fun theOrchestratorDrivesALogicClientOverTheControlChannel() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val dir = RealClients.artefacts.resolve("control-drive")
        RealClients.startServer("control-drive").use { server ->
            val lines = java.util.concurrent.CopyOnWriteArrayList<String>()
            server.onLine { lines += it }
            AgentEndpoint().use { endpoint ->
                val (control, future) = endpoint.expect()
                JdkHttpTransport(policy).use { transport ->
                    val client = RealClients.launcher(transport)
                        .launch(RealClients.config(version, agent, server, LaunchProfile.LOGIC, USER, dir.resolve("client"), control = control))
                    try {
                        val link = future.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
                        val joinedEvent = joined(link)
                        assertEquals("logic", link.hello.profile)
                        assertTrue(link.hello.minecraftVersion.isNotBlank() && link.hello.agentVersion.isNotBlank(), link.hello.toString())

                        // hello precedes the boot: requests are only answered once the client ticks
                        link.ask(::GetCurrentScreen, CurrentScreen::class.java, RealClients.JOIN_TIMEOUT)
                        assertEquals(USER, joinedEvent.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS).player)
                        client.awaitJoined(RealClients.JOIN_TIMEOUT)

                        val start = eventually("the player standing on the ground") { link.state().takeIf { it.onGround } }
                        assertEquals(USER, start.name)
                        assertEquals("minecraft:overworld", start.dimension)

                        val chunk = (floor(start.x).toInt() shr 4) to (floor(start.z).toInt() shr 4)
                        val chunks = eventually("the player's chunk to be loaded") {
                            link.ask(::GetLoadedChunks, LoadedChunks::class.java).chunks.takeIf { all -> all.any { it.x == chunk.first && it.z == chunk.second } }
                        }
                        assertTrue(chunks.size > 1, "only the player's chunk is loaded")

                        val entities = link.ask({ GetVisibleEntities(it, 64) }, VisibleEntities::class.java)
                        assertTrue(entities.entities.none { it.uuid == start.uuid }, "the player sees itself among the entities")

                        link.ask({ LookAt(it, start.x + 10, start.y + 1.62, start.z) }, Done::class.java)
                        val east = eventually("the look at east") { link.state().takeIf { kotlin.math.abs(it.yaw + 90.0) < 1.0 } }
                        assertTrue(kotlin.math.abs(east.pitch) < 5.0, east.toString())

                        link.ask({ MoveTo(it, start.x + 3, start.y, start.z) }, Done::class.java)
                        val moved = link.state()
                        assertTrue(moved.x - start.x >= 2.5, "moved ${moved.x - start.x} blocks east")

                        link.ask(::Use, Done::class.java)
                        link.ask(::Attack, Done::class.java)

                        link.ask({ Chat(it, "bw-hello") }, Done::class.java)
                        eventually("the chat line on the server") { lines.firstOrNull { "bw-hello" in it && USER in it } }
                        link.ask({ Command(it, "me waves") }, CommandResult::class.java)
                        eventually("the command on the server") { lines.firstOrNull { "$USER issued server command: /me waves" in it } }

                        val bad = link.requestRaw(UNKNOWN_ID, """{"type":"fly","id":$UNKNOWN_ID}""", REPLY_TIMEOUT).get(REPLY_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
                        assertEquals(ErrorMessage(ErrorCode.UNKNOWN_MESSAGE, "unknown message type 'fly'", UNKNOWN_ID), bad)
                        link.state()

                        link.close()
                        eventually("the client to stop") { if (client.isAlive) null else true }
                        consoleIsClean(Files.readString(client.stop().consoleLog))
                    } finally {
                        client.stop()
                    }
                }
            }
        }
    }

    /** The server withdraws a dead player's chunks, so listing the render distance anyway would report chunks the client dropped. */
    @Test
    fun aDeadPlayerOnTheDeathScreenListsNoChunks() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val dir = RealClients.artefacts.resolve("control-dead")
        RealClients.startServer("control-dead").use { server ->
            AgentEndpoint().use { endpoint ->
                val (control, future) = endpoint.expect()
                JdkHttpTransport(policy).use { transport ->
                    val client = RealClients.launcher(transport)
                        .launch(RealClients.config(version, agent, server, LaunchProfile.LOGIC, USER, dir.resolve("client"), control = control))
                    try {
                        val link = future.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
                        client.awaitJoined(RealClients.JOIN_TIMEOUT)
                        eventually("chunks around the living player") { link.ask(::GetLoadedChunks, LoadedChunks::class.java).chunks.takeIf { it.size > 1 } }

                        server.console("kill $USER")

                        eventually("the death screen") { link.ask(::GetCurrentScreen, CurrentScreen::class.java).takeIf { it.screen == "DeathScreen" } }
                        eventually("the dead player's chunk list to empty") { link.ask(::GetLoadedChunks, LoadedChunks::class.java).takeIf { it.chunks.isEmpty() } }
                    } finally {
                        client.stop()
                    }
                }
            }
        }
    }

    @Test
    fun closingTheLinkStopsTheClientGracefully() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val dir = RealClients.artefacts.resolve("control-disconnect")
        RealClients.startServer("control-disconnect").use { server ->
            val leftOnServer = CompletableFuture<String>()
            server.onLine { if ("$USER left the game" in it) leftOnServer.complete(it) }
            AgentEndpoint().use { endpoint ->
                val (control, future) = endpoint.expect()
                JdkHttpTransport(policy).use { transport ->
                    val client = RealClients.launcher(transport)
                        .launch(RealClients.config(version, agent, server, LaunchProfile.LOGIC, USER, dir.resolve("client"), control = control))
                    try {
                        val link = future.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
                        client.awaitJoined(RealClients.JOIN_TIMEOUT)
                        link.close()
                        val started = TimeSource.Monotonic.markNow()
                        val result = client.stop()
                        assertTrue(started.elapsedNow() < STOP_WITHIN, "the client took ${started.elapsedNow()} to stop")
                        assertFalse(result.forcedKill, "the client had to be killed")
                        assertEquals(0, result.exitCode)
                        leftOnServer.get(15, TimeUnit.SECONDS)
                        consoleIsClean(Files.readString(result.consoleLog))
                    } finally {
                        client.stop()
                    }
                }
            }
        }
    }

    @Test
    fun stoppingTheClientReportsStoppingAndClosesTheLinkCleanly() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val dir = RealClients.artefacts.resolve("control-client-stop")
        RealClients.startServer("control-client-stop").use { server ->
            AgentEndpoint().use { endpoint ->
                val (control, future) = endpoint.expect()
                JdkHttpTransport(policy).use { transport ->
                    val client = RealClients.launcher(transport)
                        .launch(RealClients.config(version, agent, server, LaunchProfile.LOGIC, USER, dir.resolve("client"), control = control))
                    try {
                        val link = future.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
                        client.awaitJoined(RealClients.JOIN_TIMEOUT)
                        val stopping = CompletableFuture<Stopping>()
                        link.onEvent { if (it is Stopping) stopping.complete(it) }
                        val result = client.stop()
                        assertFalse(result.forcedKill, "the client had to be killed")
                        assertEquals(Stopping("stdin-closed"), stopping.get(REPLY_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS))
                        assertEquals(LinkClosed.Clean(CloseCodes.NORMAL, "client stopping"), link.closed.get(REPLY_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS))
                        consoleIsClean(Files.readString(result.consoleLog))
                    } finally {
                        client.stop()
                    }
                }
            }
        }
    }

    @Test
    fun aProtocolVersionTheOrchestratorDoesNotSpeakIsRefusedAndStopsTheClient() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val dir = RealClients.artefacts.resolve("control-refused")
        RealClients.startServer("control-refused").use { server ->
            AgentEndpoint(supportedVersion = 0, port = 0).use { endpoint ->
                val (control, future) = endpoint.expect()
                JdkHttpTransport(policy).use { transport ->
                    val client = RealClients.launcher(transport)
                        .launch(RealClients.config(version, agent, server, LaunchProfile.LOGIC, USER, dir.resolve("client"), control = control))
                    try {
                        val refusal = assertInstanceOf(ExecutionException::class.java, runCatching { future.get(RealClients.JOIN_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS) }.exceptionOrNull())
                        assertEquals("agent speaks protocol ${ProtocolVersion.CURRENT}, orchestrator 0", refusal.cause?.message)
                        val stopping = client.awaitState(StatusLines.STOPPING, STOP_WITHIN)
                        assertEquals("control-refused", stopping["reason"], stopping.toString())
                        val started = TimeSource.Monotonic.markNow()
                        val result = client.stop()
                        assertTrue(started.elapsedNow() < STOP_WITHIN, "the client took ${started.elapsedNow()} to stop")
                        assertFalse(result.forcedKill, "the client had to be killed")
                        assertEquals(0, result.exitCode)
                        consoleIsClean(Files.readString(result.consoleLog))
                    } finally {
                        client.stop()
                    }
                }
            }
        }
    }

    private companion object {
        const val USER = "bwcontrol"
        const val UNKNOWN_ID = 99L
        const val POLL_MILLIS = 250L
        val REPLY_TIMEOUT = 20.seconds
        val WAIT = 60.seconds
        val STOP_WITHIN = 40.seconds
    }
}
