package dev.blockwright.orchestrator.api

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EventRoutesTest {
    private val fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    @Test
    fun theRetainedEventsOfASessionComeAfterTheGivenSeq() {
        fixture.run {
            val running = fixture.harness.ready()
            val path = "/v0/sessions/${running.session.id}/events"

            val all = client.call(HttpMethod.Get, path)
            assertEquals(HttpStatusCode.OK, all.status)
            val events = all.bodyAsText().json()["events"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("session_started", "joined", "session_ready"), events.map { it["type"]!!.jsonPrimitive.content })

            val seq = events.first()["seq"]!!.jsonPrimitive.content
            val later = client.call(HttpMethod.Get, "$path?after=$seq").bodyAsText().json()["events"]!!.jsonArray
            assertEquals(listOf("joined", "session_ready"), later.map { it.jsonObject["type"]!!.jsonPrimitive.content })
        }
    }

    @Test
    fun anUnknownSessionIsNotFound() {
        fixture.run {
            val response = client.call(HttpMethod.Get, "/v0/sessions/nope/events")
            assertEquals(HttpStatusCode.NotFound, response.status)
            assertEquals("not_found", response.bodyAsText().json()["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun aNegativeOrNonNumericAfterIsInvalid() {
        fixture.run {
            val running = fixture.harness.ready()
            for (after in listOf("-1", "abc", "1.5")) {
                val response = client.call(HttpMethod.Get, "/v0/sessions/${running.session.id}/events?after=$after")
                assertEquals(HttpStatusCode.BadRequest, response.status, after)
                assertEquals("invalid_request", response.bodyAsText().json()["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
            }
        }
    }

    @Test
    fun theTokenIsRequired() {
        fixture.run {
            assertEquals(HttpStatusCode.Unauthorized, client.get("/v0/sessions/x/events").status)
        }
    }
}
