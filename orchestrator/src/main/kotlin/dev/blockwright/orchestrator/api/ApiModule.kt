package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.SessionService
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets

/** The whole HTTP API; shared by [ApiServer] and the tests' test host. Authentication comes first, ahead of every route. */
fun Application.blockwrightApi(
    service: SessionService,
    bus: EventBus,
    token: ApiToken,
    maxBodyBytes: Int = ApiConfig.DEFAULT_MAX_BODY_BYTES,
) {
    tokenAuth(token)
    install(ContentNegotiation) { json(ApiJson.format) }
    install(WebSockets)
    install(StatusPages) { apiErrors() }
    routing {
        openApiRoute()
        sessionRoutes(service, maxBodyBytes)
        actionRoutes(service, maxBodyBytes)
        stateRoutes(service)
        screenshotRoutes(service)
        eventRoutes(bus, service)
    }
}
