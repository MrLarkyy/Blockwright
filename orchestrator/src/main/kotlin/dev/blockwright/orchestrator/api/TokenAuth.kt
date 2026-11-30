package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.ErrorBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respondText

private const val BEARER = "Bearer "

/** Guards every route, known or not, ahead of routing: only `Authorization: Bearer <token>` is accepted. */
internal fun Application.tokenAuth(token: ApiToken) {
    val body = ApiJson.format.encodeToString(ErrorBody.of(ApiErrorCode.UNAUTHORIZED, "a valid bearer token is required"))
    intercept(ApplicationCallPipeline.Plugins) {
        val presented = call.request.header(HttpHeaders.Authorization)?.takeIf { it.startsWith(BEARER) }?.substring(BEARER.length)
        if (presented == null || !token.matches(presented)) {
            call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
            call.respondText(body, ContentType.Application.Json, ApiErrorCode.UNAUTHORIZED.status)
            finish()
        }
    }
}
