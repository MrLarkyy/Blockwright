package dev.blockwright.orchestrator.api

import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

private const val RESOURCE = "/openapi/blockwright-v0.json"

/** Serves the hand-written OpenAPI document as it is; a test keeps it equal to the routes. */
internal fun Route.openApiRoute() {
    val document = checkNotNull(object {}.javaClass.getResource(RESOURCE)) { "$RESOURCE is missing from the build" }.readText()
    get("/v0/openapi.json") { call.respondText(document, ContentType.Application.Json) }
}
