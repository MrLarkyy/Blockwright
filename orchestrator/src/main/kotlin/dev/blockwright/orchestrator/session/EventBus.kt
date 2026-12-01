package dev.blockwright.orchestrator.session

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Fan-out of [ApiEvent]s to live subscribers, with one server-wide `seq`. Sequence and delivery are ordered together, so
 * every subscriber sees `seq` ascending. A subscriber that does not keep up is cut off alone, never slowing the others.
 * The last [RETAINED] events of each session are kept for [recent] until [forget].
 */
class EventBus(private val capacity: Int = DEFAULT_CAPACITY) {
    private val lock = Any()
    private val subscribers = CopyOnWriteArrayList<EventSubscription>()
    private val history = HashMap<String, ArrayDeque<ApiEvent>>()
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
        pack: String? = null,
        url: String? = null,
        hash: String? = null,
        required: Boolean? = null,
        status: String? = null,
        prompt: String? = null,
        cause: String? = null,
        dimension: String? = null,
        previousDimension: String? = null,
    ): ApiEvent = synchronized(lock) {
        val event = ApiEvent(
            ++seq, type, session, reason, Texts.cut(detail), Texts.cut(player), Texts.cut(screen), Texts.cut(message), Texts.cut(key),
            Texts.cut(pack), Texts.cut(url), Texts.cut(hash), required, status, Texts.cut(prompt),
            cause, Texts.cut(dimension), Texts.cut(previousDimension),
        )
        val kept = history.getOrPut(session) { ArrayDeque() }
        kept.addLast(event)
        if (kept.size > RETAINED) kept.removeFirst()
        subscribers.forEach { it.offer(event) }
        event
    }

    /** The retained events of [session] with `seq` above [after], oldest first. */
    fun recent(session: String, after: Long = 0): List<ApiEvent> =
        synchronized(lock) { history[session]?.filter { it.seq > after }.orEmpty() }

    /** Drops what is retained for [session]; its later events, if any, start a new history. */
    fun forget(session: String) {
        synchronized(lock) { history.remove(session) }
    }

    companion object {
        const val DEFAULT_CAPACITY = 256
        const val RETAINED = 256
    }
}
