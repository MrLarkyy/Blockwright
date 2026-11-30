package dev.blockwright.orchestrator.api

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TokenAuthTest {
    private val value = "t".repeat(40)

    private fun guarded(block: suspend ApplicationTestBuilder.() -> Unit) {
        runBlocking {
            testApplication {
                application {
                    tokenAuth(ApiToken.of(value))
                    routing {
                        get("/v0/ping") { call.respondText("pong") }
                        post("/v0/ping") { call.respondText("pong") }
                    }
                }
                block()
            }
        }
    }

    @Test
    fun aValidBearerTokenPasses() {
        guarded {
            val response = client.get("/v0/ping") { header(HttpHeaders.Authorization, "Bearer $value") }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("pong", response.bodyAsText())
        }
    }

    @Test
    fun everyOtherShapeGets401WithAChallenge() {
        guarded {
            val attempts = listOf<Pair<String, String?>>(
                "/v0/ping" to null,
                "/v0/ping" to "Bearer ${"x".repeat(40)}",
                "/v0/ping" to "Basic $value",
                "/v0/ping" to value,
                "/v0/ping?token=$value" to null,
                "/v0/unknown" to null,
            )
            for ((path, authorization) in attempts) {
                val response = client.get(path) { authorization?.let { header(HttpHeaders.Authorization, it) } }
                assertEquals(HttpStatusCode.Unauthorized, response.status, "$path $authorization")
                assertEquals("Bearer", response.headers[HttpHeaders.WWWAuthenticate])
                assertTrue("\"unauthorized\"" in response.bodyAsText())
            }
            assertEquals(HttpStatusCode.Unauthorized, client.post("/v0/ping").status)
        }
    }

    @Test
    fun everyOperationOfTheDocumentRefusesWithoutAValidToken() {
        ApiFixture().use { fixture ->
            fixture.run {
                val value = TEST_TOKEN.reveal()
                val operations = OpenApiResource.operations()
                assertTrue(operations.size >= 17)
                for (op in operations) {
                    val path = op.path.replace("{sessionId}", "s1")
                    val attempts = listOf<Pair<String, (HttpRequestBuilder) -> Unit>>(
                        path to { },
                        path to { it.header(HttpHeaders.Authorization, "Bearer ${"x".repeat(40)}") },
                        path to { it.header(HttpHeaders.Authorization, "Basic $value") },
                        path to { it.header(HttpHeaders.Authorization, value) },
                        "$path?token=$value" to { },
                        "$path?session=s&token=$value" to { },
                    )
                    for ((target, decorate) in attempts) {
                        val response = client.request(target) {
                            method = HttpMethod.parse(op.method)
                            decorate(this)
                        }
                        assertEquals(HttpStatusCode.Unauthorized, response.status, "${op.id} $target")
                        assertEquals("Bearer", response.headers[HttpHeaders.WWWAuthenticate], op.id)
                        assertTrue("\"unauthorized\"" in response.bodyAsText(), op.id)
                    }
                }
            }
        }
    }

    @Test
    fun aWebSocketUpgradeWithoutATokenAndAnUnknownPathGet401() {
        ApiFixture().use { fixture ->
            fixture.run {
                assertThrows(Exception::class.java) {
                    runBlocking { createClient { install(WebSockets) }.webSocket("/v0/events") { } }
                }
                assertEquals(HttpStatusCode.Unauthorized, client.get("/v0/nothing/here").status)
                assertEquals(HttpStatusCode.NotFound, client.call(HttpMethod.Get, "/v0/nothing/here").status)
            }
        }
    }

    @Test
    fun anUnknownPathWithTheTokenIs404() {
        guarded {
            val response = client.get("/v0/unknown") { header(HttpHeaders.Authorization, "Bearer $value") }
            assertEquals(HttpStatusCode.NotFound, response.status)
        }
    }
}
