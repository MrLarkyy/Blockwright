package dev.blockwright.orchestrator.api

import dev.blockwright.protocol.message.ChunkCoord
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.EntityInfo
import dev.blockwright.protocol.message.GetVisibleEntities
import dev.blockwright.protocol.message.LoadedChunks
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.VisibleEntities
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class StateApiTest {
    private val fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    @Test
    fun playerStateIsTheRepliesFieldsWithoutTheId() {
        fixture.run {
            val running = fixture.harness.ready()
            fixture.answer(running.agent) {
                PlayerState(it.id, "bot_1", "u-1", 1.5, 64.0, -2.0, 90.0, 10.0, 0.0, -0.1, 0.0, true, 20.0, 18, "survival", "minecraft:overworld")
            }
            val body = client.call(HttpMethod.Get, "/v0/sessions/${running.session.id}/state/player").bodyAsText().json()
            assertEquals("bot_1", body["name"]!!.jsonPrimitive.content)
            assertEquals("1.5", body["x"]!!.jsonPrimitive.content)
            assertEquals("minecraft:overworld", body["dimension"]!!.jsonPrimitive.content)
            assertFalse("id" in body)
        }
    }

    @Test
    fun chunksEntitiesAndScreenAreMapped() {
        fixture.run {
            val running = fixture.harness.ready()
            val base = "/v0/sessions/${running.session.id}/state"

            fixture.answer(running.agent) { LoadedChunks(it.id, listOf(ChunkCoord(1, -2))) }
            val chunks = client.call(HttpMethod.Get, "$base/chunks").bodyAsText().json()["chunks"]!!.jsonArray
            assertEquals(1, chunks.size)

            val seen = fixture.answer(running.agent) { VisibleEntities(it.id, listOf(EntityInfo(7, "minecraft:zombie", "u", "Zombie", 1.0, 2.0, 3.0))) }
            val entities = client.call(HttpMethod.Get, "$base/entities?radius=10").bodyAsText().json()["entities"]!!.jsonArray
            assertEquals(1, entities.size)
            assertEquals(10, (seen.get(WAIT, TimeUnit.SECONDS) as GetVisibleEntities).radius)

            fixture.answer(running.agent) { CurrentScreen(it.id, "InventoryScreen", "Inventory") }
            val screen = client.call(HttpMethod.Get, "$base/screen").bodyAsText().json()
            assertEquals("InventoryScreen", screen["screen"]!!.jsonPrimitive.content)

            fixture.answer(running.agent) { CurrentScreen(it.id) }
            assertEquals("{}", client.call(HttpMethod.Get, "$base/screen").bodyAsText())
        }
    }

    @Test
    fun aBadRadiusIs400() {
        fixture.run {
            val running = fixture.harness.ready()
            for (radius in listOf("0", "129", "abc", "-1")) {
                val response = client.call(HttpMethod.Get, "/v0/sessions/${running.session.id}/state/entities?radius=$radius")
                assertEquals(HttpStatusCode.BadRequest, response.status, radius)
            }
        }
    }

    private companion object {
        const val WAIT = 10L
    }
}
