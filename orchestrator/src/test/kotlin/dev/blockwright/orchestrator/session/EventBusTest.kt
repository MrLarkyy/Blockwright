package dev.blockwright.orchestrator.session

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EventBusTest {
    private fun EventSubscription.drain(): List<ApiEvent> = generateSequence { events.tryReceive().getOrNull() }.toList()

    @Test
    fun sequenceNumbersGrowAcrossSessions() {
        val bus = EventBus()
        val all = bus.subscribe()
        bus.publish(ApiEventType.SESSION_STARTED, "a")
        bus.publish(ApiEventType.SESSION_STARTED, "b")
        bus.publish(ApiEventType.SESSION_READY, "a")

        assertEquals(listOf(1L, 2L, 3L), all.drain().map { it.seq })
    }

    @Test
    fun aSessionFilterOnlySeesItsSession() {
        val bus = EventBus()
        val only = bus.subscribe("a")
        bus.publish(ApiEventType.SESSION_STARTED, "a")
        bus.publish(ApiEventType.SESSION_STARTED, "b")

        assertEquals(listOf("a"), only.drain().map { it.session })
    }

    @Test
    fun textsFromTheServerAreCut() {
        val bus = EventBus()
        val sub = bus.subscribe()
        bus.publish(ApiEventType.DISCONNECTED, "a", detail = "x".repeat(1000))

        assertEquals(256, sub.drain().single().detail!!.length)
    }

    @Test
    fun overflowedSubscriberIsCutOffAndOthersContinue() = runBlocking<Unit> {
        val bus = EventBus(capacity = 2)
        val slow = bus.subscribe()
        val fast = bus.subscribe()
        val seen = mutableListOf<Long>()
        repeat(3) {
            bus.publish(ApiEventType.SESSION_STARTED, "a")
            seen += fast.events.receive().seq
        }

        assertEquals(listOf(1L, 2L, 3L), seen)
        assertTrue(slow.overflowed)
        assertFalse(fast.overflowed)
        assertEquals(listOf(1L, 2L), slow.drain().map { it.seq })
        assertTrue(slow.events.receiveCatching().isClosed)
        bus.publish(ApiEventType.SESSION_STARTED, "a")
        assertEquals(4L, fast.events.receive().seq)
    }

    @Test
    fun recentKeepsTheLast256EventsOfASessionAndFiltersByAfter() {
        val bus = EventBus()
        repeat(300) { bus.publish(ApiEventType.SCREEN_CHANGED, "a") }
        bus.publish(ApiEventType.SCREEN_CHANGED, "b")

        val kept = bus.recent("a")
        assertEquals(256, kept.size)
        assertEquals(45L, kept.first().seq)
        assertEquals(300L, kept.last().seq)
        assertEquals(listOf(299L, 300L), bus.recent("a", after = 298).map { it.seq })
        assertEquals(listOf(301L), bus.recent("b").map { it.seq })
        assertEquals(emptyList<ApiEvent>(), bus.recent("a", after = 300))
        assertEquals(emptyList<ApiEvent>(), bus.recent("unknown"))
    }

    @Test
    fun forgetDropsOnlyThatSessionsHistory() {
        val bus = EventBus()
        bus.publish(ApiEventType.SESSION_STARTED, "a")
        bus.publish(ApiEventType.SESSION_STARTED, "b")
        bus.forget("a")

        assertEquals(emptyList<ApiEvent>(), bus.recent("a"))
        assertEquals(1, bus.recent("b").size)
    }
}
