package dev.blockwright.orchestrator.api

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respondText

private const val BEARER = "Bearer "
private const val UNAUTHORIZED_BODY = """{"error":{"code":"unauthorized","message":"a valid bearer token is required"}}"""

/** Guards every route, known or not, ahead of routing: only `Authorization: Bearer <token>` is accepted. */
internal fun Application.tokenAuth(token: ApiToken) {
    intercept(ApplicationCallPipeline.Plugins) {
        val presented = call.request.header(HttpHeaders.Authorization)?.takeIf { it.startsWith(BEARER) }?.substring(BEARER.length)
        if (presented == null || !token.matches(presented)) {
            call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
            call.respondText(UNAUTHORIZED_BODY, ContentType.Application.Json, HttpStatusCode.Unauthorized)
            finish()
        }
    }
}
