package dev.blockwright.orchestrator.api

import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.plugin
import io.ktor.server.routing.RoutingNode
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.routing.getAllRoutes
import io.swagger.v3.parser.OpenAPIV3Parser
import io.swagger.v3.parser.core.models.ParseOptions
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenApiDocumentTest {
    private val fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    private val expectedOperationIds = setOf(
        "getOpenApi", "listClients", "createSession", "listSessions", "getSession", "endSession", "moveTo", "lookAt", "use",
        "attack", "sendChat", "runCommand", "suggestCommand", "getPlayerState", "getLoadedChunks", "getVisibleEntities", "getCurrentScreen", "listEvents", "streamEvents",
    )

    @Test
    fun theDocumentIsServedAsJsonWithTheToken() {
        fixture.run {
            val response = client.call(HttpMethod.Get, "/v0/openapi.json")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
            assertEquals(OpenApiResource.text, response.bodyAsText())
        }
    }

    @Test
    fun swaggerParserFindsNothingToComplainAbout() {
        val result = OpenAPIV3Parser().readContents(OpenApiResource.text, null, ParseOptions().apply { isResolve = true })
        assertEquals(emptyList<String>(), result.messages.orEmpty())
        assertNotNull(result.openAPI)
    }

    @Test
    fun theDocumentsOperationsAreExactlyTheRoutes() {
        fixture.run {
            client.call(HttpMethod.Get, "/v0/openapi.json")
            val routes = fixture.application.plugin(RoutingRoot).getAllRoutes().mapNotNull(::operationOf).toSet()
            val documented = OpenApiResource.operations().map { it.method to it.path }.toSet()
            assertEquals(documented, routes)
        }
    }

    @Test
    fun operationIdsAreUniqueAndAreTheDocumentedOnes() {
        val ids = OpenApiResource.operations().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(expectedOperationIds, ids.toSet())
    }

    @Test
    fun everyOperationDeclares401AndTheDocumentIsBearerProtected() {
        val paths = OpenApiResource.root["paths"]!!.jsonObject
        for (op in OpenApiResource.operations()) {
            val responses = paths[op.path]!!.jsonObject[op.method.lowercase()]!!.jsonObject["responses"]!!.jsonObject
            assertTrue("401" in responses, "${op.id} declares 401")
        }
        assertTrue("bearer" in OpenApiResource.root["security"].toString())
        assertTrue("127.0.0.1" in OpenApiResource.root["servers"].toString())
    }

    /** `(method, path)` of a route that answers a method; a WebSocket route counts as GET. */
    private fun operationOf(node: RoutingNode): Pair<String, String>? {
        val parts = node.toString().split('/').filter { it.isNotEmpty() }
        val method = parts.firstOrNull { it.startsWith("(method:") }?.removePrefix("(method:")?.removeSuffix(")") ?: return null
        val path = parts.filterNot { it.startsWith("(") }.joinToString("/", prefix = "/")
        return method to path
    }
}
