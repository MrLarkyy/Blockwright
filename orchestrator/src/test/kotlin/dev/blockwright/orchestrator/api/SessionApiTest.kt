package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.launch.OfflineUuid
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.protocol.ResourcePackPolicy
import dev.blockwright.protocol.message.Joined
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionApiTest {
    private var fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    private fun create(username: String = "bot_1") =
        """{"server":{"host":"127.0.0.1","port":25565},"username":"$username"}"""

    @Test
    fun createReturns201StartingAndTurnsReadyWhenTheClientJoins() {
        fixture.run {
            val response = client.call(HttpMethod.Post, "/v0/sessions", create())
            assertEquals(HttpStatusCode.Created, response.status)
            val body = response.bodyAsText().json()
            assertEquals("starting", body["state"]!!.jsonPrimitive.content)
            assertEquals("bot_1", body["username"]!!.jsonPrimitive.content)
            val id = body["id"]!!.jsonPrimitive.content

            fixture.harness.spawner.next().connect().send(Joined("bot_1"))
            fixture.harness.next(ApiEventType.SESSION_READY)

            val got = client.call(HttpMethod.Get, "/v0/sessions/$id").bodyAsText().json()
            assertEquals("ready", got["state"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun theResourcePackPolicyDefaultsToAcceptAndReachesTheSpawner() {
        fixture.run {
            val default = client.call(HttpMethod.Post, "/v0/sessions", create("bot_1")).bodyAsText().json()
            assertEquals("accept", default["resourcePackPolicy"]!!.jsonPrimitive.content)
            assertEquals(ResourcePackPolicy.ACCEPT, fixture.harness.spawner.requests.single().resourcePackPolicy)

            val body = """{"server":{"host":"127.0.0.1","port":25565},"username":"bot_2","resourcePackPolicy":"fail_download"}"""
            val created = client.call(HttpMethod.Post, "/v0/sessions", body).bodyAsText().json()
            assertEquals("fail_download", created["resourcePackPolicy"]!!.jsonPrimitive.content)
            assertEquals(ResourcePackPolicy.FAIL_DOWNLOAD, fixture.harness.spawner.requests.last().resourcePackPolicy)
            val got = client.call(HttpMethod.Get, "/v0/sessions/${created["id"]!!.jsonPrimitive.content}").bodyAsText().json()
            assertEquals("fail_download", got["resourcePackPolicy"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun listAndClientsShowTheSession() {
        fixture.run {
            val id = client.call(HttpMethod.Post, "/v0/sessions", create()).bodyAsText().json()["id"]!!.jsonPrimitive.content
            val sessions = client.call(HttpMethod.Get, "/v0/sessions").bodyAsText()
            assertEquals(listOf(id), sessions.jsonObjects().map { it["id"]!!.jsonPrimitive.content })
            val clients = client.call(HttpMethod.Get, "/v0/clients").bodyAsText().jsonObjects()
            assertEquals(1, clients.size)
            assertEquals(id, clients.single()["session"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun endReturns202AndPublishesSessionEndedReleased() {
        fixture.run {
            val running = fixture.harness.ready()
            val response = client.call(HttpMethod.Delete, "/v0/sessions/${running.session.id}")
            assertEquals(HttpStatusCode.Accepted, response.status)
            val body = response.bodyAsText().json()
            assertEquals("ended", body["state"]!!.jsonPrimitive.content)
            assertEquals("released", body["endReason"]!!.jsonPrimitive.content)
            assertEquals("released", fixture.harness.next(ApiEventType.SESSION_ENDED).reason)
        }
    }

    @Test
    fun invalidValuesAreRefusedWith400() {
        fixture.run {
            val bodies = listOf(
                """{"server":{"host":"bad host!","port":25565}}""",
                """{"server":{"host":"127.0.0.1","port":0}}""",
                """{"server":{"host":"127.0.0.1","port":70000}}""",
                """{"server":{"host":"127.0.0.1","port":25565},"username":"x y"}""",
                """{"server":{"host":"127.0.0.1","port":25565},"profile":"nope"}""",
                """{"server":{"host":"127.0.0.1","port":25565},"resourcePackPolicy":"bogus"}""",
                """{"server":{"host":"127.0.0.1","port":25565},"surprise":1}""",
                """{"server":{"host":"127.0.0.1"}}""",
                "not json",
                "",
            )
            for (body in bodies) {
                val response = client.call(HttpMethod.Post, "/v0/sessions", body)
                assertEquals(HttpStatusCode.BadRequest, response.status, body)
                assertTrue("\"invalid_request\"" in response.bodyAsText(), body)
            }
            assertEquals(0, fixture.harness.service.list().size)
        }
    }

    @Test
    fun unknownSessionIs404() {
        fixture.run {
            for (method in listOf(HttpMethod.Get, HttpMethod.Delete)) {
                val response = client.call(method, "/v0/sessions/nope")
                assertEquals(HttpStatusCode.NotFound, response.status)
                assertTrue("\"not_found\"" in response.bodyAsText())
            }
        }
    }

    @Test
    fun aFullPoolIs503PoolFull() {
        fixture.close()
        fixture = ApiFixture(PoolConfig(maxClients = 1))
        fixture.run {
            assertEquals(HttpStatusCode.Created, client.call(HttpMethod.Post, "/v0/sessions", create("bot_1")).status)
            val second = client.call(HttpMethod.Post, "/v0/sessions", create("bot_2"))
            assertEquals(HttpStatusCode.ServiceUnavailable, second.status)
            assertTrue("\"pool_full\"" in second.bodyAsText())
        }
    }

    @Test
    fun aBodyOverTheLimitIs413() {
        fixture.run {
            val response = client.call(HttpMethod.Post, "/v0/sessions", """{"server":{"host":"${"a".repeat(70_000)}","port":1}}""")
            assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
            assertTrue("\"payload_too_large\"" in response.bodyAsText())
            assertEquals(0, fixture.harness.service.list().size)
        }
    }

    @Test
    fun errorsUseTheSharedBodyAndNoSecrets() {
        fixture.run {
            val response = client.get("/v0/sessions/nope") { bearer() }
            val error = response.bodyAsText().json()["error"]!!.toString()
            assertTrue("\"code\":\"not_found\"" in error)
            assertTrue(fixture.token.reveal() !in error)
        }
    }

    @Test
    fun aLiveNameIsRefusedWith409IdentityInUseAndTheSessionShowsItsIdentity() {
        fixture.run {
            val first = client.call(HttpMethod.Post, "/v0/sessions", create("bot_1"))
            val body = first.bodyAsText().json()
            assertEquals("bot_1", body["username"]!!.jsonPrimitive.content)
            assertEquals("offline", body["identity"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(OfflineUuid.of("bot_1").toString(), body["uuid"]!!.jsonPrimitive.content)

            val second = client.call(HttpMethod.Post, "/v0/sessions", create("BOT_1"))
            assertEquals(HttpStatusCode.Conflict, second.status)
            assertTrue("\"identity_in_use\"" in second.bodyAsText())

            val pooled = client.call(HttpMethod.Post, "/v0/sessions", """{"server":{"host":"127.0.0.1","port":25565},"identity":{"type":"offline","pool":"bot"}}""")
            assertEquals("bot1", pooled.bodyAsText().json()["username"]!!.jsonPrimitive.content)
        }
    }
}
