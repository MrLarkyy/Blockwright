package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import kotlinx.coroutines.channels.Channel

/**
 * The events of a run in arrival order, for steps that wait on them. Positions count every event ever added; entries
 * before the position given to [discardBefore] are dropped, so a long run holds only what a later step can still ask for.
 */
internal class EventLog {
    private val items = ArrayList<ApiEvent>()
    private var dropped = 0
    private val changed = Channel<Unit>(Channel.CONFLATED)

    /** The position the next event gets. */
    val size: Int get() = synchronized(items) { dropped + items.size }

    /** How many events are held. */
    val held: Int get() = synchronized(items) { items.size }

    fun add(event: ApiEvent) {
        synchronized(items) { items += event }
        changed.trySend(Unit)
    }

    /** Forgets the events before position [position]; positions of the rest do not change. */
    fun discardBefore(position: Int) {
        synchronized(items) {
            val count = (position - dropped).coerceIn(0, items.size)
            items.subList(0, count).clear()
            dropped += count
        }
    }

    fun find(from: Int, match: (ApiEvent) -> Boolean): IndexedValue<ApiEvent>? = synchronized(items) {
        (maxOf(from, dropped) until dropped + items.size).firstOrNull { match(items[it - dropped]) }?.let { IndexedValue(it, items[it - dropped]) }
    }

    /** The first event at or after position [from] that matches, waiting for it; the caller bounds the wait. */
    suspend fun await(from: Int, match: (ApiEvent) -> Boolean): IndexedValue<ApiEvent> {
        while (true) {
            find(from, match)?.let { return it }
            changed.receive()
        }
    }
}
