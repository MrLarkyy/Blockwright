package dev.blockwright.orchestrator.session

import dev.blockwright.launcher.account.AccountException
import dev.blockwright.launcher.account.AccountRecord
import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.launcher.launch.OfflineUuid
import dev.blockwright.launcher.launch.OnlineAccess
import dev.blockwright.orchestrator.pool.ClientHealth
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.pool.PoolFullException
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.Disconnected
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.MoveTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class SessionServiceTest {
    private var harness = SessionHarness()

    @AfterEach
    fun stop() = harness.close()

    private fun slowHarness() {
        harness.close()
        harness = SessionHarness(requestTimeout = 100.milliseconds)
    }

    private fun invalid(request: SessionRequest) {
        assertThrows(IllegalArgumentException::class.java) { harness.service.create(request) }
    }

    @Test
    fun createRefusesInvalidValues(): Unit {
        invalid(SessionRequest("127.0.0.1", 25565, "a b"))
        invalid(SessionRequest("bad host", 25565))
        invalid(SessionRequest("127.0.0.1", 0))
        invalid(SessionRequest("127.0.0.1", 65536))
        invalid(SessionRequest("127.0.0.1", 25565, profile = "turbo"))
        assertEquals(0, harness.pool.health().size)
    }

    @Test
    fun createdSessionStartsAndListsItsClient() {
        val session = harness.service.create(SessionRequest("127.0.0.1", 25565))

        assertEquals(SessionState.STARTING, session.state)
        assertEquals("logic", session.profile)
        assertEquals(session, harness.service.get(session.id))
        assertEquals(listOf(session), harness.service.list())
        assertEquals(listOf(session.id), harness.service.clients().map { it.session })
        assertEquals(ClientHealth.STARTING, harness.service.clients().single().health)
        assertEquals(ApiEventType.SESSION_STARTED, harness.next(ApiEventType.SESSION_STARTED).type)
    }

    @Test
    fun aFullPoolRefusesTheNextSession() {
        harness.close()
        harness = SessionHarness(PoolConfig(maxClients = 1))
        harness.create()

        assertThrows(PoolFullException::class.java) { harness.create("bot_2") }
        assertEquals(1, harness.service.list().size)
    }

    @Test
    fun unknownSessionIsNotFound() {
        assertThrows(SessionException.NotFound::class.java) { harness.service.get("nope") }
        assertThrows(SessionException.NotFound::class.java) { harness.service.end("nope") }
    }

    @Test
    fun endingTwiceEmitsOneSessionEnded() {
        val running = harness.ready()
        harness.service.end(running.session.id)
        harness.service.end(running.session.id)

        running.session.client!!.stopped.get()
        assertEquals(EndReason.RELEASED, running.session.endReason)
        assertEquals(1, harness.drain().count { it.type == ApiEventType.SESSION_ENDED })
        assertEquals(1, running.client.stops.get())
    }

    @Test
    fun actionOnStartingOrEndedSessionIsRefused() = runBlocking<Unit> {
        val session = harness.create()
        assertThrows(SessionException.NotReady::class.java) { runBlocking { harness.service.act(session.id, SessionAction.Use) } }

        harness.service.end(session.id)
        assertThrows(SessionException.Ended::class.java) { runBlocking { harness.service.act(session.id, SessionAction.Use) } }
    }

    @Test
    fun moveToSendsTheFrameAndMapsDone() = runBlocking<Unit> {
        val running = harness.ready()
        val outcome = async(Dispatchers.IO) { harness.service.act(running.session.id, SessionAction.MoveTo(1.0, 64.0, -3.5)) }

        val frame = running.agent.next() as MoveTo
        assertEquals(MoveTo(frame.id, 1.0, 64.0, -3.5), frame)
        running.agent.send(Done(frame.id))
        assertEquals(AgentOutcome.Replied(Done(frame.id)), outcome.await())
    }

    @Test
    fun agentErrorIsAFailedOutcome() = runBlocking<Unit> {
        val running = harness.ready()
        val outcome = async(Dispatchers.IO) { harness.service.act(running.session.id, SessionAction.Attack) }

        val frame = running.agent.next() as AgentRequest
        running.agent.send(ErrorMessage(ErrorCode.BUSY, "x".repeat(1000), frame.id))
        val failed = assertInstanceOf(AgentOutcome.Failed::class.java, outcome.await())
        assertEquals(ErrorCode.BUSY, failed.code)
        assertEquals(256, failed.message.length)
    }

    @Test
    fun queryMapsTheReply() = runBlocking<Unit> {
        val running = harness.ready()
        val outcome = async(Dispatchers.IO) { harness.service.query(running.session.id, SessionQuery.CurrentScreen) }

        val frame = running.agent.next() as AgentRequest
        running.agent.send(CurrentScreen(frame.id, "TitleScreen"))
        assertEquals(AgentOutcome.Replied(CurrentScreen(frame.id, "TitleScreen")), outcome.await())
    }

    @Test
    fun unansweredRequestTimesOut() = runBlocking<Unit> {
        slowHarness()
        val running = harness.ready()

        assertEquals(AgentOutcome.TimedOut, harness.service.act(running.session.id, SessionAction.Use))
    }

    @Test
    fun moveToWaitsForItsTicksOnTop() {
        assertTrue(10.seconds + 50.milliseconds * 200 == SessionAction.MoveTo(0.0, 0.0, 0.0).timeout(10.seconds))
        assertTrue(10.seconds == SessionAction.Use.timeout(10.seconds))
    }

    @Test
    fun commandAndSuggestWaitForTheirTicksOnTop() {
        assertEquals(10.seconds + 50.milliseconds * 20, SessionAction.Command("time set day").timeout(10.seconds))
        assertEquals(10.seconds + 50.milliseconds * 200, SessionAction.Command("time set day", 200).timeout(10.seconds))
        assertEquals(10.seconds + 50.milliseconds * 100, SessionAction.Suggest("gamemode ").timeout(10.seconds))
    }

    @Test
    fun valuesTheProtocolRefusesAreInvalid() = runBlocking<Unit> {
        val running = harness.ready()

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.service.act(running.session.id, SessionAction.MoveTo(0.0, 0.0, 0.0, tolerance = 17.0)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { harness.service.query(running.session.id, SessionQuery.VisibleEntities(radius = 0)) }
        }
    }

    @Test
    fun aSessionThatEndsMidRequestEndsTheRequest() = runBlocking<Unit> {
        val running = harness.ready()
        val outcome = async(Dispatchers.IO) { runCatching { harness.service.act(running.session.id, SessionAction.MoveTo(5.0, 64.0, 5.0)) } }

        running.agent.next()
        running.agent.abort()
        assertInstanceOf(SessionException.Ended::class.java, outcome.await().exceptionOrNull())
    }

    @Test
    fun closeEndsEveryLiveSessionEvenWhenManyEndedOnesAreKept() {
        harness.close()
        harness = SessionHarness(PoolConfig(maxClients = 150))
        val clients = (1..102).map {
            val session = harness.service.create(SessionRequest("127.0.0.1", 25565, "bot_$it"))
            session to harness.spawner.next()
        }
        clients.take(100).forEach { (session, _) -> harness.service.end(session.id) }

        harness.service.close()

        harness.pool.close()
        assertTrue(clients.all { (_, client) -> client.stops.get() >= 1 })
        assertTrue(clients.takeLast(2).all { (session, _) -> session.state == SessionState.ENDED })
    }

    @Test
    fun eventsOfASessionAreKeptUntilItIsDroppedFromTheEndedOnes() {
        harness.close()
        harness = SessionHarness(PoolConfig(maxClients = 150))
        val sessions = (1..101).map {
            harness.service.create(SessionRequest("127.0.0.1", 25565, "bot_$it")).also { harness.spawner.next() }
        }
        sessions.forEach { harness.service.end(it.id) }

        assertEquals(emptyList<ApiEvent>(), harness.bus.recent(sessions.first().id))
        assertThrows(SessionException.NotFound::class.java) { harness.service.events(sessions.first().id, 0) }
        assertEquals(listOf(ApiEventType.SESSION_STARTED, ApiEventType.SESSION_ENDED), harness.service.events(sessions.last().id, 0).map { it.type })
    }

    private val notch = AccountRecord("069a79f4-44e9-4726-a5be-fca90e38aaf5", "Notch", "client")

    private fun withAccounts() {
        harness.close()
        harness = SessionHarness(accounts = object : AccountSource {
            override fun list() = listOf(notch)

            override fun access(ref: String): OnlineAccess = throw AccountException("not used")
        })
    }

    @Test
    fun aRefusalBeforeTheJoinEndsTheSessionAsOnlineModeRequiredAtOnce() {
        val session = harness.create()
        val agent = harness.spawner.next().connect()
        val started = System.nanoTime()

        agent.send(Disconnected("Failed to log in: the session is invalid", "disconnect.loginFailedInfo"))

        assertEquals(EndReason.ONLINE_MODE_REQUIRED, session.whenEnded.get(5, TimeUnit.SECONDS))
        assertTrue((System.nanoTime() - started) < 5_000_000_000L)
        assertEquals("Failed to log in: the session is invalid", session.endDetail)
        val events = harness.drain()
        val disconnected = events.single { it.type == ApiEventType.DISCONNECTED }
        assertEquals("disconnect.loginFailedInfo", disconnected.key)
        val ended = events.single { it.type == ApiEventType.SESSION_ENDED }
        assertEquals("online_mode_required", ended.reason)
        assertTrue(disconnected.seq < ended.seq)
    }

    @Test
    fun aKickedMicrosoftSessionIsAnAccountRejection() {
        withAccounts()
        val session = harness.service.create(SessionRequest("127.0.0.1", 25565, identity = IdentityRequest.MicrosoftAccount("notch")))
        val agent = harness.spawner.next().connect()

        agent.send(Disconnected("Invalid session", "multiplayer.disconnect.unverified_username"))

        assertEquals(EndReason.ACCOUNT_REJECTED, session.whenEnded.get(5, TimeUnit.SECONDS))
        assertEquals("Notch", session.username)
        assertEquals(UUID.fromString(notch.uuid), session.uuid)
    }

    @Test
    fun anAccountThatCannotBeUsedEndsTheSessionAsAccountRejected() {
        withAccounts()
        harness.spawner.failure = AccountException("the sign-in of Notch expired; sign in again")

        val session = harness.service.create(SessionRequest("127.0.0.1", 25565, identity = IdentityRequest.MicrosoftAccount("Notch")))

        assertEquals(EndReason.ACCOUNT_REJECTED, session.whenEnded.get(5, TimeUnit.SECONDS))
        assertTrue("expired" in session.endDetail.orEmpty())
    }

    @Test
    fun aMicrosoftSessionSpawnsTheClientWithTheAccountUuid() {
        withAccounts()

        harness.service.create(SessionRequest("127.0.0.1", 25565, identity = IdentityRequest.MicrosoftAccount("Notch")))
        harness.service.create(SessionRequest("127.0.0.1", 25565, username = "bot_2"))
        harness.spawner.next()
        harness.spawner.next()

        val (microsoft, offline) = harness.spawner.requests.sortedBy { it.account == null }
        assertEquals(notch.uuid, microsoft.account)
        assertEquals("Notch", microsoft.username)
        assertNull(offline.account)
    }

    @Test
    fun aSecondLiveSessionWithTheSameNameIsRefusedUntilTheFirstEnds() {
        val first = harness.create("bot_1")

        assertThrows(SessionException.IdentityInUse::class.java) { harness.create("BOT_1") }
        assertEquals(1, harness.pool.health().size)

        harness.service.end(first.id)
        harness.create("bot_1")
    }

    @Test
    fun aNameIsFreedWhenThePoolRefusesTheSpawn() {
        harness.close()
        harness = SessionHarness(PoolConfig(maxClients = 1))
        harness.create("bot_1")

        assertThrows(PoolFullException::class.java) { harness.create("bot_2") }
        harness.service.list().forEach { harness.service.end(it.id).client!!.stopped.get(5, TimeUnit.SECONDS) }
        harness.create("bot_2")
    }

    @Test
    fun aFailedStartFreesTheNameToo() {
        harness.spawner.failure = IllegalStateException("no java")
        val first = harness.create("bot_1")
        assertEquals(EndReason.START_FAILED, first.whenEnded.get(5, TimeUnit.SECONDS))

        harness.spawner.failure = null
        harness.create("bot_1")
    }

    @Test
    fun poolSessionsGetCountingNamesWithTheirUuids() {
        val sessions = (1..3).map { harness.service.create(SessionRequest("127.0.0.1", 25565, identity = IdentityRequest.OfflinePool("bot"))) }

        assertEquals(listOf("bot1", "bot2", "bot3"), sessions.map { it.username })
        assertEquals(OfflineUuid.of("bot2"), sessions[1].uuid)
        assertEquals("bot", sessions[0].identity.pool)
    }

    @Test
    fun usernameAndIdentityTogetherAreInvalid() {
        invalid(SessionRequest("127.0.0.1", 25565, username = "bot_1", identity = IdentityRequest.OfflinePool("bot")))
    }
}
