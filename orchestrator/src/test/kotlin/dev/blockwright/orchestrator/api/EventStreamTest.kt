package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.EventPayload
import dev.blockwright.protocol.message.ScreenChanged
import dev.blockwright.protocol.message.SystemMessage
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class EventStreamTest {
    private var fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    private suspend fun ApplicationTestBuilder.stream(path: String = "/v0/events", block: suspend DefaultClientWebSocketSession.() -> Unit) {
        createClient { install(WebSockets) }.webSocket(path, request = { bearer() }) { block() }
    }

    /** Publishes probes until the server side has subscribed, so no later event is missed. */
    private suspend fun DefaultClientWebSocketSession.subscribed(session: String) {
        var seen = false
        withTimeout(WAIT) {
            while (!seen) {
                fixture.harness.bus.publish(session, EventPayload.ScreenChanged(PROBE))
                val frame = withTimeoutOrNull(PROBE_WAIT) { incoming.receive() }
                seen = frame != null && event(frame).screen == PROBE
            }
        }
    }

    private fun event(frame: Frame): ApiEvent = ApiJson.format.decodeFromString(ApiEvent.serializer(), (frame as Frame.Text).readText())

    private suspend fun DefaultClientWebSocketSession.next(): ApiEvent = withTimeout(WAIT) {
        var event = event(incoming.receive())
        while (event.screen == PROBE) event = event(incoming.receive())
        event
    }

    @Test
    fun eventsArriveInSequenceWithAgentEventsWrappedWithTheSession() {
        fixture.run {
            stream {
                subscribed("probe")
                val running = fixture.harness.ready()
                running.agent.send(ScreenChanged("InventoryScreen"))
                val seen = mutableListOf<ApiEvent>()
                while (seen.none { it.type == ApiEventType.SCREEN_CHANGED }) seen += next()
                assertTrue(seen.map { it.seq }.zipWithNext().all { (a, b) -> b > a })
                val types = seen.map { it.type }
                assertTrue(types.indexOf(ApiEventType.SESSION_STARTED) < types.indexOf(ApiEventType.JOINED))
                assertTrue(types.indexOf(ApiEventType.JOINED) < types.indexOf(ApiEventType.SESSION_READY))
                val screen = seen.last()
                assertEquals(running.session.id, screen.session)
                assertEquals("InventoryScreen", screen.screen)
            }
        }
    }

    @Test
    fun aSystemMessageFromTheAgentBecomesAnEventWithMessageAndKey() {
        fixture.run {
            stream {
                subscribed("probe")
                val running = fixture.harness.ready()
                running.agent.send(SystemMessage("Unknown command", "command.unknown.command"))
                val seen = mutableListOf<ApiEvent>()
                while (seen.none { it.type == ApiEventType.SYSTEM_MESSAGE }) seen += next()
                val event = seen.last()
                assertEquals(running.session.id, event.session)
                assertEquals("Unknown command", event.message)
                assertEquals("command.unknown.command", event.key)
            }
        }
    }

    @Test
    fun theSessionParameterFiltersTheStream() {
        fixture.run {
            val other = fixture.harness.create()
            stream("/v0/events?session=wanted") {
                subscribed("wanted")
                fixture.harness.bus.publish(other.id, EventPayload.Joined("other"))
                fixture.harness.bus.publish("wanted", EventPayload.Joined("mine"))
                val event = next()
                assertEquals("wanted", event.session)
                assertEquals("mine", event.player)
            }
        }
    }

    @Test
    fun aSubscriberThatFallsBehindIsClosedWith1013AndTheServerGoesOn() {
        fixture.close()
        fixture = ApiFixture(eventCapacity = 1)
        fixture.run {
            stream {
                subscribed("slow")
                repeat(FLOOD) { fixture.harness.bus.publish("slow", EventPayload.Joined("p$it")) }
                incoming.consumeEach { }
                assertEquals(CloseReason.Codes.TRY_AGAIN_LATER.code, closeReason.await()?.code)
            }
            stream("/v0/events?session=fresh") {
                subscribed("fresh")
                fixture.harness.bus.publish("fresh", EventPayload.Joined("again"))
                assertEquals("again", next().player)
            }
        }
    }

    private companion object {
        const val PROBE = "probe"
        const val FLOOD = 500
        val PROBE_WAIT = 50.milliseconds
        val WAIT = 10.seconds
    }
}
