package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.ActionResultBody
import dev.blockwright.orchestrator.api.dto.ChatBody
import dev.blockwright.orchestrator.api.dto.CommandBody
import dev.blockwright.orchestrator.api.dto.CommandResultBody
import dev.blockwright.orchestrator.api.dto.LookAtBody
import dev.blockwright.orchestrator.api.dto.MoveToBody
import dev.blockwright.orchestrator.api.dto.SuggestBody
import dev.blockwright.orchestrator.api.dto.SuggestionsBody
import dev.blockwright.orchestrator.session.SessionAction
import dev.blockwright.orchestrator.session.SessionService
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.Suggestions
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

private const val ACTIONS = "$SESSION_PATH/actions"

internal fun Route.actionRoutes(service: SessionService, maxBodyBytes: Int) {
    post("$ACTIONS/move-to") { call.perform(service, call.jsonBody<MoveToBody>(maxBodyBytes).toAction()) }
    post("$ACTIONS/look-at") { call.perform(service, call.jsonBody<LookAtBody>(maxBodyBytes).toAction()) }
    post("$ACTIONS/use") { call.perform(service, SessionAction.Use) }
    post("$ACTIONS/attack") { call.perform(service, SessionAction.Attack) }
    post("$ACTIONS/chat") { call.perform(service, call.jsonBody<ChatBody>(maxBodyBytes).toAction()) }
    post("$ACTIONS/command") {
        val reply = service.act(call.sessionId(), call.jsonBody<CommandBody>(maxBodyBytes).toAction()).expect<CommandResult>()
        call.respond(CommandResultBody.of(reply))
    }
    post("$ACTIONS/suggest") {
        val reply = service.act(call.sessionId(), call.jsonBody<SuggestBody>(maxBodyBytes).toAction()).expect<Suggestions>()
        call.respond(SuggestionsBody.of(reply))
    }
}

private suspend fun ApplicationCall.perform(service: SessionService, action: SessionAction) {
    service.act(sessionId(), action).expect<Done>()
    respond(ActionResultBody.DONE)
}
