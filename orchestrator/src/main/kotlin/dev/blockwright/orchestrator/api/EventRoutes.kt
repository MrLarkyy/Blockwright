package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.EventBus
import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch

/**
 * `GET /v0/events[?session=<id>]` upgraded to a WebSocket: one JSON text frame per event until the client closes.
 * A client that falls too far behind is closed with 1013 (try again later); frames it sends are ignored.
 */
internal fun Route.eventRoutes(bus: EventBus) {
    webSocket("/v0/events") {
        val subscription = bus.subscribe(call.request.queryParameters["session"])
        try {
            launch {
                try {
                    incoming.consumeEach { }
                } finally {
                    subscription.close()
                }
            }
            for (event in subscription.events) send(Frame.Text(ApiJson.format.encodeToString(ApiEvent.serializer(), event)))
            if (subscription.overflowed) close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "too many events behind"))
        } finally {
            subscription.close()
        }
    }
}
