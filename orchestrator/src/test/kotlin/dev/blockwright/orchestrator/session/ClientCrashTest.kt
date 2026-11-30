package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.Stopping
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit

class ClientCrashTest {
    private val harness = SessionHarness()

    @AfterEach
    fun stop() = harness.close()

    private fun assertCleanedUp(running: SessionHarness.Running) {
        running.session.client!!.stopped.get(10, TimeUnit.SECONDS)
        assertEquals(SessionState.ENDED, running.session.state)
        assertTrue(harness.service.clients().isEmpty())
        assertEquals(1, running.client.stops.get())
        assertEquals(0, harness.endpoint.pendingExpectations)
    }

    @Test
    fun processExitWithLinkOpenEndsClientCrashed() {
        val running = harness.ready()
        running.client.exited.complete(137)

        val ended = harness.next(ApiEventType.SESSION_ENDED)
        assertEquals("client_crashed", ended.reason)
        assertEquals(running.session.id, ended.session)
        assertCleanedUp(running)
    }

    @Test
    fun linkAbortedWithProcessAliveEndsClientCrashed() {
        val running = harness.ready()
        running.agent.abort()

        assertEquals("client_crashed", harness.next(ApiEventType.SESSION_ENDED).reason)
        assertCleanedUp(running)
        assertEquals(EndReason.CLIENT_CRASHED, running.session.endReason)
    }

    @Test
    fun stoppingThenCleanCloseEndsClientStopped() {
        val running = harness.ready()
        running.agent.send(Stopping("quit"))
        running.agent.close()

        assertEquals("client_stopped", harness.next(ApiEventType.SESSION_ENDED).reason)
        assertCleanedUp(running)
    }

    @Test
    fun disconnectedBeforeJoinEndsStartFailed() {
        val session = harness.create()
        val client = harness.spawner.next()
        client.connect().send(Disconnected("kicked: not whitelisted"))

        val ended = harness.next(ApiEventType.SESSION_ENDED)
        assertEquals("start_failed", ended.reason)
        assertEquals("kicked: not whitelisted", ended.detail)
        session.client!!.stopped.get(10, TimeUnit.SECONDS)
        assertEquals(1, client.stops.get())
        assertEquals(0, harness.endpoint.pendingExpectations)
    }

    @Test
    fun joinedRightAfterWelcomeMakesSessionReady() {
        val session = harness.create()
        val agent = harness.spawner.next().connect()
        agent.send(Joined("bot_1"))

        assertEquals(ApiEventType.SESSION_READY, harness.next(ApiEventType.SESSION_READY).type)
        assertEquals(SessionState.READY, session.state)
    }

    @Test
    fun releaseAndCrashTogetherEmitOneSessionEnded() {
        val running = harness.ready()
        val barrier = CyclicBarrier(2)
        val crash = Thread {
            barrier.await()
            running.client.exited.complete(137)
        }
        crash.start()
        barrier.await()
        harness.service.end(running.session.id)
        crash.join()

        running.session.client!!.stopped.get(10, TimeUnit.SECONDS)
        val ends = harness.drain().filter { it.type == ApiEventType.SESSION_ENDED }
        assertEquals(1, ends.size)
        assertEquals(1, running.client.stops.get())
    }
}
