package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.EventBus

/**
 * Every event of one session, once and in `seq` order: what the bus retained before this was opened, then the live
 * ones. It subscribes first and reads the retained events second, so nothing falls between the two.
 */
internal class SessionEvents(private val bus: EventBus, private val session: String) : AutoCloseable {
    private val subscription = bus.subscribe(session)

    /** Delivers events until [close]; throws [EventsLostException] when the subscription was cut off for lagging. */
    suspend fun collect(onEvent: (ApiEvent) -> Unit) {
        var last = 0L
        for (event in bus.recent(session)) {
            onEvent(event)
            last = event.seq
        }
        for (event in subscription.events) {
            if (event.seq <= last) continue
            onEvent(event)
            last = event.seq
        }
        if (subscription.overflowed) throw EventsLostException()
    }

    override fun close() = subscription.close()
}
