package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.EventPage
import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.SessionService
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch

/**
 * `GET /v0/sessions/{sessionId}/events?after=<seq>` answers the retained history for clients that poll.
 * `GET /v0/events[?session=<id>]` upgraded to a WebSocket: one JSON text frame per event until the client closes.
 * A client that falls too far behind is closed with 1013 (try again later); frames it sends are ignored.
 */
internal fun Route.eventRoutes(bus: EventBus, service: SessionService) {
    get("$SESSION_PATH/events") {
        call.respond(EventPage(service.events(call.sessionId(), call.after())))
    }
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

private fun ApplicationCall.after(): Long {
    val raw = request.queryParameters["after"] ?: return 0
    return raw.toLongOrNull()?.takeIf { it >= 0 } ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "after must be a whole number, 0 or more")
}
