package dev.blockwright.orchestrator.session

import dev.blockwright.launcher.account.AccountSource
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.ClientPool
import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.protocol.message.Joined
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A service on a real control endpoint with fake clients; every thing it starts is stopped by [close]. */
class SessionHarness(
    config: PoolConfig = PoolConfig(),
    requestTimeout: Duration = 10.seconds,
    eventCapacity: Int = EventBus.DEFAULT_CAPACITY,
    accounts: AccountSource? = null,
    screenshotRoot: Path? = null,
    screenshotTimeout: Duration = 120.seconds,
) : AutoCloseable {
    val endpoint = AgentEndpoint()
    val spawner = FakeClientSpawner(endpoint, screenshotRoot)
    val pool = ClientPool(spawner, config)
    val bus = EventBus(eventCapacity)
    val service = SessionService(pool, bus, requestTimeout, Identities(accounts), screenshotTimeout)
    private val events = bus.subscribe()

    class Running(val session: Session, val client: FakeClient, val agent: TestAgentClient)

    fun create(name: String = "bot_1", profile: String? = null): Session = service.create(SessionRequest("127.0.0.1", 25565, name, profile))

    /** A session whose agent said hello and joined, with the `session_ready` event consumed. */
    fun ready(profile: String? = null): Running {
        val session = create(profile = profile)
        val client = spawner.next()
        val agent = client.connect()
        agent.send(Joined("bot_1"))
        next(ApiEventType.SESSION_READY)
        return Running(session, client, agent)
    }

    /** The next event of [type] on the stream, skipping others. */
    fun next(type: ApiEventType): ApiEvent = runBlocking {
        withTimeout(WAIT) {
            var event = events.events.receive()
            while (event.type != type) event = events.events.receive()
            event
        }
    }

    /** What is on the stream right now. */
    fun drain(): List<ApiEvent> = generateSequence { events.events.tryReceive().getOrNull() }.toList()

    override fun close() {
        spawner.disconnectAgents()
        service.close()
        pool.close()
        endpoint.close()
        events.close()
    }

    private companion object {
        val WAIT = 10.seconds
    }
}
