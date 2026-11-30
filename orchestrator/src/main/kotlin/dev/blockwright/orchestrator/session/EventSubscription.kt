package dev.blockwright.orchestrator.session

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

/**
 * One consumer of the [EventBus]. [events] ends after [close], or when the consumer fell [capacity] events behind:
 * then [overflowed] is true and the consumer should be disconnected (WebSocket close 1013); other consumers go on.
 */
class EventSubscription internal constructor(
    val session: String?,
    capacity: Int,
    private val onClose: (EventSubscription) -> Unit,
) : AutoCloseable {
    private val channel = Channel<ApiEvent>(capacity)

    @Volatile var overflowed = false
        private set

    val events: ReceiveChannel<ApiEvent> get() = channel

    internal fun offer(event: ApiEvent) {
        if (session != null && session != event.session) return
        val sent = channel.trySend(event)
        if (sent.isFailure && !sent.isClosed) {
            overflowed = true
            channel.close()
            onClose(this)
        }
    }

    override fun close() {
        channel.close()
        onClose(this)
    }
}
