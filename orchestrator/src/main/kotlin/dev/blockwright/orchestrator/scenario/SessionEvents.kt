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
        for (event in bus.recent(session)) deliver(event, onEvent)
        for (event in subscription.events) deliver(event, onEvent)
        if (subscription.overflowed) throw EventsLostException()
    }

    /** Delivers what was already published and is waiting; call it once [collect] has stopped. */
    fun drain(onEvent: (ApiEvent) -> Unit) {
        bus.recent(session).forEach { deliver(it, onEvent) }
        while (true) {
            val event = subscription.events.tryReceive().getOrNull() ?: break
            deliver(event, onEvent)
        }
    }

    @Synchronized
    private fun deliver(event: ApiEvent, onEvent: (ApiEvent) -> Unit) {
        if (event.seq <= last) return
        last = event.seq
        onEvent(event)
    }

    private var last = 0L

    override fun close() = subscription.close()
}
