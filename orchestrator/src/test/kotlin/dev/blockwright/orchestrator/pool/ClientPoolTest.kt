package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.launch.LaunchProfile
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.GetCurrentScreen
import dev.blockwright.protocol.message.Joined
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ClientPoolTest {
    private val endpoint = AgentEndpoint()
    private val spawner = FakeClientSpawner(endpoint)
    private var pool: ClientPool? = null
    private val request = SpawnRequest("127.0.0.1", 25565, "bot_1", LaunchProfile.LOGIC)

    private fun pool(config: PoolConfig = PoolConfig()) = ClientPool(spawner, config).also { pool = it }

    @AfterEach
    fun stop() {
        spawner.disconnectAgents()
        pool?.close()
        endpoint.close()
    }

    private fun await(future: CompletableFuture<*>) = future.get(10, TimeUnit.SECONDS)

    @Test
    fun startTimeoutCancelsExpectationAndStops() {
        val pool = pool(PoolConfig(startTimeout = 100.milliseconds))
        val listener = RecordingListener()
        val handle = pool.spawn(request, listener)
        val client = spawner.next()

        assertEquals(ClientEnd.Kind.START_FAILED, listener.awaitEnd().kind)
        await(handle.stopped)
        assertEquals(1, client.stops.get())
        assertTrue(client.link.isCompletedExceptionally)
        assertEquals(0, endpoint.pendingExpectations)
        assertTrue(pool.health().isEmpty())
    }

    @Test
    fun launchFailureFreesCapacity() {
        val pool = pool(PoolConfig(maxClients = 1))
        spawner.failure = IllegalStateException("no java")
        val listener = RecordingListener()
        await(pool.spawn(request, listener).stopped)

        assertEquals(ClientEnd(ClientEnd.Kind.START_FAILED, "no java"), listener.awaitEnd())
        assertEquals(0, endpoint.pendingExpectations)
        spawner.failure = null
        pool.spawn(request, RecordingListener())
        assertEquals(1, pool.health().size)
    }

    @Test
    fun concurrentCreatesNeverExceedMax() {
        val pool = pool(PoolConfig(maxClients = 2))
        val gate = CountDownLatch(1)
        spawner.gate = gate
        val executor = Executors.newFixedThreadPool(8)
        try {
            val attempts = (1..8).map {
                executor.submit<Boolean> {
                    try {
                        pool.spawn(request, RecordingListener())
                        true
                    } catch (_: PoolFullException) {
                        false
                    }
                }
            }
            val accepted = attempts.count { it.get(10, TimeUnit.SECONDS) }
            assertEquals(2, accepted)
            assertEquals(2, pool.health().size)
        } finally {
            gate.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun releaseAndCrashTogetherEmitOneEnd() {
        val pool = pool()
        val listener = RecordingListener()
        val handle = pool.spawn(request, listener)
        val client = spawner.next()
        client.connect()
        listener.awaitLink()
        val barrier = CyclicBarrier(2)
        val racer = Thread {
            barrier.await()
            client.exited.complete(137)
        }
        racer.start()
        barrier.await()
        pool.release(handle.id)
        racer.join()

        await(handle.stopped)
        assertEquals(1, listener.endCount.get())
        assertEquals(1, client.stops.get())
    }

    @Test
    fun unresponsiveProbeEndsSession() {
        val pool = pool(PoolConfig(probeInterval = 50.milliseconds, probeTimeout = 50.milliseconds, probeFailures = 2))
        val listener = RecordingListener()
        val handle = pool.spawn(request, listener)
        val client = spawner.next()
        client.connect().send(Joined("bot_1"))

        assertEquals(ClientEnd.Kind.UNRESPONSIVE, listener.awaitEnd().kind)
        await(handle.stopped)
        assertEquals(1, client.stops.get())
    }

    @Test
    fun errorReplyCountsAsHealthy() {
        val pool = pool(PoolConfig(probeInterval = 20.milliseconds, probeTimeout = 5.seconds, probeFailures = 1))
        val listener = RecordingListener()
        pool.spawn(request, listener)
        val agent = spawner.next().connect()
        agent.send(Joined("bot_1"))
        repeat(3) {
            val probe = agent.next() as GetCurrentScreen
            agent.send(ErrorMessage(ErrorCode.NOT_IN_WORLD, "no world", probe.id))
        }

        assertFalse(listener.isEnded)
        assertEquals(ClientHealth.HEALTHY, pool.health().single().health)
    }

    @Test
    fun closeStopsEveryClient() {
        val pool = pool()
        pool.spawn(request, RecordingListener())
        pool.spawn(request, RecordingListener())
        val clients = listOf(spawner.next(), spawner.next())
        clients.forEach { it.connect() }

        pool.close()

        assertEquals(listOf(1, 1), clients.map { it.stops.get() })
        assertTrue(pool.health().isEmpty())
        assertEquals(0, endpoint.pendingExpectations)
        assertThrows(PoolClosedException::class.java) { pool.spawn(request, RecordingListener()) }
    }
}
