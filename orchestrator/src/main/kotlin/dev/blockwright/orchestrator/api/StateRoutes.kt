package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.ChunksBody
import dev.blockwright.orchestrator.api.dto.EntitiesBody
import dev.blockwright.orchestrator.api.dto.PlayerStateBody
import dev.blockwright.orchestrator.api.dto.ScreenBody
import dev.blockwright.orchestrator.session.SessionQuery
import dev.blockwright.orchestrator.session.SessionService
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.VisibleEntities
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

private const val STATE = "$SESSION_PATH/state"

internal fun Route.stateRoutes(service: SessionService) {
    get("$STATE/player") {
        call.respond(PlayerStateBody.of(service.query(call.sessionId(), SessionQuery.PlayerState).expect<PlayerState>()))
    }
    get("$STATE/chunks") {
        call.respond(ChunksBody(service.query(call.sessionId(), SessionQuery.LoadedChunks).expect<LoadedChunks>().chunks))
    }
    get("$STATE/entities") {
        val query = SessionQuery.VisibleEntities(call.radius())
        call.respond(EntitiesBody(service.query(call.sessionId(), query).expect<VisibleEntities>().entities))
    }
    get("$STATE/screen") {
        val screen = service.query(call.sessionId(), SessionQuery.CurrentScreen).expect<CurrentScreen>()
        call.respond(ScreenBody(screen.screen, screen.title))
    }
}

private fun ApplicationCall.radius(): Int? {
    val raw = request.queryParameters["radius"] ?: return null
    return raw.toIntOrNull() ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "radius must be a whole number")
}
