package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.ClientBody
import dev.blockwright.orchestrator.api.dto.CreateSessionBody
import dev.blockwright.orchestrator.api.dto.SessionBody
import dev.blockwright.orchestrator.session.SessionService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post

internal const val SESSION_PATH = "/v0/sessions/{sessionId}"

internal fun ApplicationCall.sessionId(): String = parameters["sessionId"].orEmpty()

internal fun Route.sessionRoutes(service: SessionService, maxBodyBytes: Int) {
    get("/v0/clients") { call.respond(service.clients().map(ClientBody::of)) }
    get("/v0/sessions") { call.respond(service.list().map(SessionBody::of)) }
    post("/v0/sessions") {
        val body = call.jsonBody<CreateSessionBody>(maxBodyBytes)
        call.respond(HttpStatusCode.Created, SessionBody.of(service.create(body.toRequest())))
    }
    get(SESSION_PATH) { call.respond(SessionBody.of(service.get(call.sessionId()))) }
    delete(SESSION_PATH) { call.respond(HttpStatusCode.Accepted, SessionBody.of(service.end(call.sessionId()))) }
}
