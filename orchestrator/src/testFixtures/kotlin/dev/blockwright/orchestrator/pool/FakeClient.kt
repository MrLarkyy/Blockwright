package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.launch.ControlEndpoint
import dev.blockwright.orchestrator.control.AgentLink
import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Welcome
import org.junit.jupiter.api.Assertions.assertEquals
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/** A client without a process: the test plays its agent over a real control connection and decides when it exits. */
class FakeClient(
    override val link: CompletableFuture<AgentLink>,
    private val control: ControlEndpoint,
    override val screenshotDir: Path? = null,
    /** The name the client was started with. */
    val username: String = "",
    /** While it yields a latch, a stop blocks until it is counted down. */
    private val stopGate: () -> CountDownLatch? = { null },
) : PooledClient {
    override val pid: Long = 4242
    override val exited = CompletableFuture<Int?>()
    val stops = AtomicInteger()

    /** Completes when the first stop begins. */
    val stopEntered = CompletableFuture<Unit>()
    private val agents = CopyOnWriteArrayList<TestAgentClient>()

    /** What [keepLog] writes; null for a client without a console log. */
    @Volatile var console: String? = null

    /** Runs once [keepLog] has written. */
    @Volatile var onLogKept: () -> Unit = {}

    override fun keepLog(target: Path): Boolean {
        Files.writeString(target, console ?: return false)
        onLogKept()
        return true
    }

    override fun stop() {
        stops.incrementAndGet()
        stopEntered.complete(Unit)
        stopGate()?.await()
        exited.complete(0)
    }

    /** Connects the agent and completes the handshake. */
    fun connect(): TestAgentClient {
        val agent = TestAgentClient.connect(control.url, "Bearer ${control.token}").getOrThrow()
        agents += agent
        agent.send(Hello(ProtocolVersion.CURRENT, "1.0", "26.3", "logic"))
        assertEquals(Welcome(ProtocolVersion.CURRENT), agent.next())
        return agent
    }

    fun disconnectAgents() = agents.forEach { runCatching { it.abort() } }
}
