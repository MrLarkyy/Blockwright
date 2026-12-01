package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.orchestrator.session.EventPayload
import dev.blockwright.orchestrator.session.EventBus
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SessionEventsTest {
    @Test
    fun `events published before the subscription opened are delivered once, then the live ones`() {
        val bus = EventBus()
        bus.publish("s", EventPayload.SessionStarted)
        bus.publish("other", EventPayload.Joined())
        val events = SessionEvents(bus, "s")
        bus.publish("s", EventPayload.SessionReady)
        val seen = ArrayList<ApiEvent>()
        runBlocking {
            val job = launch { events.collect { seen += it } }
            withTimeout(5_000) { while (seen.size < 2) kotlinx.coroutines.yield() }
            bus.publish("s", EventPayload.Joined())
            withTimeout(5_000) { while (seen.size < 3) kotlinx.coroutines.yield() }
            job.cancelAndJoin()
        }
        events.close()
        assertEquals(listOf(ApiEventType.SESSION_STARTED, ApiEventType.SESSION_READY, ApiEventType.JOINED), seen.map { it.type })
        assertEquals(seen.map { it.seq }.sorted(), seen.map { it.seq })
    }

    @Test
    fun `drain delivers what was published and not yet read, once`() {
        val bus = EventBus()
        bus.publish("s", EventPayload.SessionStarted)
        val events = SessionEvents(bus, "s")
        bus.publish("s", EventPayload.SessionReady)
        bus.publish("s", EventPayload.Joined())
        val seen = ArrayList<ApiEvent>()

        events.drain { seen += it }
        events.drain { seen += it }
        events.close()

        assertEquals(listOf(ApiEventType.SESSION_STARTED, ApiEventType.SESSION_READY, ApiEventType.JOINED), seen.map { it.type })
    }

    @Test
    fun `a subscriber that fell behind is reported, not silently completed`() {
        val bus = EventBus(capacity = 2)
        val events = SessionEvents(bus, "s")
        repeat(5) { bus.publish("s", EventPayload.SystemMessage()) }
        assertThrows<EventsLostException> { runBlocking { withTimeout(5_000) { events.collect { } } } }
        events.close()
    }
}
