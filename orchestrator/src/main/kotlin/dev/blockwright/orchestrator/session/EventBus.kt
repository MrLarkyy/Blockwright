package dev.blockwright.orchestrator.session

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Fan-out of [ApiEvent]s to live subscribers, with one server-wide `seq`. Sequence and delivery are ordered together, so
 * every subscriber sees `seq` ascending. A subscriber that does not keep up is cut off alone, never slowing the others.
 */
class EventBus(private val capacity: Int = DEFAULT_CAPACITY) {
    private val lock = Any()
    private val subscribers = CopyOnWriteArrayList<EventSubscription>()
    private var seq = 0L

    init {
        require(capacity >= 1) { "capacity must be at least 1" }
    }

    /** Events from now on, optionally only those of [session]. */
    fun subscribe(session: String? = null): EventSubscription =
        EventSubscription(session, capacity) { subscribers.remove(it) }.also { subscribers += it }

    fun publish(
        type: ApiEventType,
        session: String,
        reason: String? = null,
        detail: String? = null,
        player: String? = null,
        screen: String? = null,
        message: String? = null,
        key: String? = null,
    ): ApiEvent = synchronized(lock) {
        val event = ApiEvent(++seq, type, session, reason, Texts.cut(detail), Texts.cut(player), Texts.cut(screen), Texts.cut(message), Texts.cut(key))
        subscribers.forEach { it.offer(event) }
        event
    }

    companion object {
        const val DEFAULT_CAPACITY = 256
    }
}
