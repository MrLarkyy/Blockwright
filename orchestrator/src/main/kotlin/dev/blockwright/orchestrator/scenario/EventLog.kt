package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import kotlinx.coroutines.channels.Channel

/** The events of a run in arrival order, for steps that wait on them. */
internal class EventLog {
    private val items = ArrayList<ApiEvent>()
    private val changed = Channel<Unit>(Channel.CONFLATED)

    val size: Int get() = synchronized(items) { items.size }

    fun add(event: ApiEvent) {
        synchronized(items) { items += event }
        changed.trySend(Unit)
    }

    fun find(from: Int, match: (ApiEvent) -> Boolean): IndexedValue<ApiEvent>? = synchronized(items) {
        (from until items.size).firstOrNull { match(items[it]) }?.let { IndexedValue(it, items[it]) }
    }

    /** The first event at or after position [from] that matches, waiting for it; the caller bounds the wait. */
    suspend fun await(from: Int, match: (ApiEvent) -> Boolean): IndexedValue<ApiEvent> {
        while (true) {
            find(from, match)?.let { return it }
            changed.receive()
        }
    }
}
