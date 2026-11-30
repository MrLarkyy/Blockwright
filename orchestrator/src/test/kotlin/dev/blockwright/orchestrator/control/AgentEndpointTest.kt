package dev.blockwright.orchestrator.control

import dev.blockwright.launcher.launch.ControlEndpoint
import dev.blockwright.protocol.ProtocolVersion
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetPlayerState
import dev.blockwright.protocol.message.Hello
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.AgentEvent
import dev.blockwright.protocol.message.Use
import dev.blockwright.protocol.message.Welcome
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.http.WebSocketHandshakeException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AgentEndpointTest {
    private val endpoint = AgentEndpoint()

    @AfterEach
    fun stop() {
        endpoint.close()
    }

    private val hello = Hello(ProtocolVersion.CURRENT, "1.0", "26.3", "logic")

    private fun status(result: Result<TestAgentClient>): Int =
        ((result.exceptionOrNull() as ExecutionException).cause as WebSocketHandshakeException).response.statusCode()

    private fun connected(control: ControlEndpoint): TestAgentClient =
        TestAgentClient.connect(control.url, "Bearer ${control.token}").getOrThrow()

    private fun welcomed(control: ControlEndpoint, link: CompletableFuture<AgentLink>): Pair<TestAgentClient, AgentLink> {
        val agent = connected(control)
        agent.send(hello)
        assertEquals(Welcome(ProtocolVersion.CURRENT), agent.next())
        return agent to link.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun `a missing or wrong token is refused with 401 before any upgrade`(): Unit {
        val (control, link) = endpoint.expect()
        assertEquals(401, status(TestAgentClient.connect(control.url, null)))
        assertEquals(401, status(TestAgentClient.connect(control.url, "Bearer ${"0".repeat(32)}")))
        assertEquals(401, status(TestAgentClient.connect(control.url, control.token)))
        assertTrue(!link.isDone)
    }

    @Test
    fun `a token admits one connection and a welcomed token gets 401`(): Unit {
        val (control, link) = endpoint.expect()
        welcomed(control, link)
        assertEquals(0, endpoint.pendingExpectations)
        assertEquals(401, status(TestAgentClient.connect(control.url, "Bearer ${control.token}")))
    }

    @Test
    fun `a cancelled expectation is removed and its token gets 401`(): Unit {
        val (control, link) = endpoint.expect()
        assertEquals(1, endpoint.pendingExpectations)
        link.cancel(false)
        assertEquals(0, endpoint.pendingExpectations)
        assertEquals(401, status(TestAgentClient.connect(control.url, "Bearer ${control.token}")))
    }

    @Test
    fun `a hello after the launch was cancelled is closed with 1000`(): Unit {
        val (control, link) = endpoint.expect()
        val agent = connected(control)
        link.cancel(false)
        agent.send(hello)
        assertEquals(1000, agent.closed.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `closing fails the pending links and empties the endpoint`(): Unit {
        AgentEndpoint().use { other ->
            val (_, link) = other.expect()
            other.close()
            assertInstanceOf(AgentRefusedException::class.java, assertInstanceOf(ExecutionException::class.java, runCatching { link.get(10, TimeUnit.SECONDS) }.exceptionOrNull()).cause)
            assertEquals(0, other.pendingExpectations)
        }
    }

    @Test
    fun `the url is on this machine and the port is the endpoint's`(): Unit {
        val (control, _) = endpoint.expect()
        assertEquals("127.0.0.1", control.url.host)
        assertEquals(endpoint.port, control.url.port)
        assertEquals("ws://127.0.0.1:${endpoint.port}/agent", control.url.toString())
    }

    @Test
    fun `a version mismatch answers an error, closes 4001 and fails the link`(): Unit {
        AgentEndpoint(supportedVersion = ProtocolVersion.CURRENT + 1, port = 0).use { other ->
            val (control, link) = other.expect()
            val agent = connected(control)
            agent.send(hello)
            assertEquals(ErrorMessage(ErrorCode.VERSION_MISMATCH, "agent speaks protocol ${ProtocolVersion.CURRENT}, orchestrator ${ProtocolVersion.CURRENT + 1}"), agent.next())
            assertEquals(4001, agent.closed.get(10, TimeUnit.SECONDS))
            val failure = assertInstanceOf(ExecutionException::class.java, runCatching { link.get(10, TimeUnit.SECONDS) }.exceptionOrNull())
            assertInstanceOf(AgentRefusedException::class.java, failure.cause)
        }
    }

    @Test
    fun `anything but a hello first answers handshake_required and closes 4000`(): Unit {
        val (control, link) = endpoint.expect()
        val agent = connected(control)
        agent.send(Done(1))
        assertEquals(ErrorCode.HANDSHAKE_REQUIRED, (agent.next() as ErrorMessage).code)
        assertEquals(4000, agent.closed.get(10, TimeUnit.SECONDS))
        assertTrue(runCatching { link.get(10, TimeUnit.SECONDS) }.isFailure)
    }

    @Test
    fun `a reply is matched to its request by id and an error reply too`(): Unit {
        val (control, future) = endpoint.expect()
        val (agent, link) = welcomed(control, future)
        val first = link.request(GetPlayerState(7), 10.seconds)
        val second = link.request(Use(8), 10.seconds)
        assertEquals(GetPlayerState(7), agent.next())
        assertEquals(Use(8), agent.next())
        agent.send(ErrorMessage(ErrorCode.NOT_IN_WORLD, "not in a world", 8))
        agent.send(Done(7))
        assertEquals(Done(7), first.get(10, TimeUnit.SECONDS))
        assertEquals(ErrorMessage(ErrorCode.NOT_IN_WORLD, "not in a world", 8), second.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a request without an answer times out and the id can be used again`(): Unit {
        val (control, future) = endpoint.expect()
        val (_, link) = welcomed(control, future)
        val silent = link.request(Use(1), 200.milliseconds)
        val failure = assertInstanceOf(ExecutionException::class.java, runCatching { silent.get(10, TimeUnit.SECONDS) }.exceptionOrNull())
        assertInstanceOf(TimeoutException::class.java, failure.cause)
        assertTrue(!link.request(Use(1), 10.seconds).isDone)
    }

    @Test
    fun `events reach the listeners and unknown or malformed frames are answered with the id`(): Unit {
        val (control, future) = endpoint.expect()
        val (agent, link) = welcomed(control, future)
        val events = mutableListOf<AgentEvent>()
        link.onEvent { events += it }
        agent.send(Joined("Bot"))
        agent.sendRaw("""{"type":"fly","id":99}""")
        assertEquals(ErrorMessage(ErrorCode.UNKNOWN_MESSAGE, "unknown message type 'fly'", 99), agent.next())
        agent.sendRaw("not json")
        assertEquals(ErrorCode.MALFORMED, (agent.next() as ErrorMessage).code)
        assertEquals(listOf<AgentEvent>(Joined("Bot")), events)
    }

    @Test
    fun `a close frame with 1000 is a clean end and a dropped connection an abort`(): Unit {
        val (control, future) = endpoint.expect()
        val (agent, link) = welcomed(control, future)
        agent.close(1000)
        assertEquals(LinkClosed.Clean(1000, "test"), link.closed.get(10, TimeUnit.SECONDS))

        val (second, secondFuture) = endpoint.expect()
        val (dropping, secondLink) = welcomed(second, secondFuture)
        dropping.abort()
        assertInstanceOf(LinkClosed.Aborted::class.java, secondLink.closed.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `closing the link sends a normal close and fails requests still waiting`(): Unit {
        val (control, future) = endpoint.expect()
        val (agent, link) = welcomed(control, future)
        val waiting = link.request(Use(1), 10.seconds)
        link.close()
        assertEquals(1000, agent.closed.get(10, TimeUnit.SECONDS))
        assertTrue(runCatching { waiting.get(10, TimeUnit.SECONDS) }.isFailure)
        assertEquals(LinkClosed.Clean(1000, "orchestrator closing"), link.closed.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a frame beyond 64 KiB ends the connection`(): Unit {
        val (control, future) = endpoint.expect()
        val (agent, link) = welcomed(control, future)
        agent.sendRaw("x".repeat(70_000))
        assertInstanceOf(LinkClosed.Aborted::class.java, link.closed.get(10, TimeUnit.SECONDS))
        assertEquals(1009, agent.closed.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `the server does not listen beyond loopback`(): Unit {
        val other = NetworkInterface.getNetworkInterfaces().asSequence()
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress && it is java.net.Inet4Address }
            ?: return
        val refused = runCatching { Socket().use { it.connect(InetSocketAddress(other, endpoint.port), 1000) } }.exceptionOrNull()
        assertTrue(refused is ConnectException || refused is SocketTimeoutException, "connected to $other: $refused")
    }

    @Test
    fun `closing the endpoint fails the links still expected`(): Unit {
        val (_, link) = endpoint.expect()
        endpoint.close()
        assertTrue(runCatching { link.get(10, TimeUnit.SECONDS) }.isFailure)
    }
}
