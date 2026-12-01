package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.pool.PoolConfig
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A real offline Paper server that requires a resource pack, one session per policy. The client answers the pack
 * prompt itself: `accept` downloads (digest only) and loads, `decline` is kicked (Paper kicks a required pack only on
 * `declined`), `fail_download` and a swapped body report `failed_download` and still join (any other final answer lets
 * the configuration finish), `timeout` stays silent after `accepted`. Runs only in `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class ResourcePackIntegrationTest {
    private class Outcome(val session: JsonObject, val events: List<JsonObject>, val pack: UUID, val pack0: PackHttpServer)

    @Test
    fun acceptDownloadsTheDigestOnlyAndJoins() {
        val outcome = run("accept") { api, id -> api.awaitReady(id) }
        assertEquals(listOf("accepted", "downloaded", "successfully_loaded"), statuses(outcome))
        assertEquals(listOf(outcome.pack.toString()), offered(outcome).map { it.str("pack") })
        assertEquals(outcome.pack0.url, offered(outcome).single().str("url"))
        assertEquals(outcome.pack0.sha1, offered(outcome).single().str("hash"))
        assertEquals("true", offered(outcome).single().str("required"))
        assertTrue(outcome.pack0.requests >= 1, "the client never fetched the pack")
        assertTrue(types(outcome).indexOf("session_ready") > types(outcome).lastIndexOf("resource_pack_status"), "ready before the pack was loaded: ${types(outcome)}")
    }

    @Test
    fun declineIsKickedBeforeReady() {
        val outcome = run("decline") { api, id -> api.awaitEnded(id, ENDED_WITHIN) }
        assertEquals(listOf("declined"), statuses(outcome))
        assertNoReady(outcome)
        assertEquals("start_failed", outcome.session.str("endReason"))
        val kick = outcome.events.filter { it.str("type") == "disconnected" }
        assertEquals(listOf("multiplayer.requiredTexturePrompt.disconnect"), kick.map { it.str("key") })
        println("resource pack decline: endReason=${outcome.session.str("endReason")} kick=$kick events=${types(outcome)}")
    }

    @Test
    fun failDownloadReportsThePolicyAndStillJoins() {
        val outcome = run("fail_download") { api, id -> api.awaitReady(id) }
        assertEquals(listOf("accepted", "failed_download"), statuses(outcome))
        assertEquals("policy", statusEvents(outcome).last().str("detail"))
        assertEquals(0, outcome.pack0.requests, "fail_download must not touch the network")
    }

    @Test
    fun aSwappedBodyFailsTheHashCheck() {
        val outcome = run("accept", tamper = true) { api, id -> api.awaitReady(id) }
        assertEquals(listOf("accepted", "failed_download"), statuses(outcome))
        assertEquals("hash_mismatch", statusEvents(outcome).last().str("detail"))
    }

    @Test
    fun timeoutAnswersAcceptedThenStaysSilentAndEndsCleanlyOnRelease() {
        val outcome = run("timeout", settle = { api, id ->
            val joinMark = TimeSource.Monotonic.markNow()
            while (api.events(id).none { it.str("type") == "resource_pack_status" }) {
                check(joinMark.elapsedNow() < RealClients.JOIN_TIMEOUT) { "the client never answered the pack prompt" }
                assertNotEquals("ended", api.session(id).str("state"), "the session ended before the pack prompt")
                Thread.sleep(POLL_MILLIS)
            }
            val mark = TimeSource.Monotonic.markNow()
            while (mark.elapsedNow() < SILENT_FOR) {
                assertNotEquals("ready", api.session(id).str("state"), "a silent client must not become ready")
                assertNotEquals("ended", api.session(id).str("state"), "a silent client was dropped within $SILENT_FOR")
                Thread.sleep(POLL_MILLIS)
            }
            api.session(id)
        })
        assertEquals(listOf("accepted"), statuses(outcome))
        assertNoReady(outcome)
    }

    private fun run(policy: String, tamper: Boolean = false, settle: (IntegrationApi, String) -> JsonObject): Outcome {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val name = "resource-pack-$policy${if (tamper) "-tampered" else ""}"
        val artefacts = RealClients.artefacts.resolve(name)
        artefacts.toFile().deleteRecursively()
        val pack = UUID.randomUUID()
        PackHttpServer().use { packs ->
            val properties = mapOf(
                "resource-pack" to packs.url,
                "resource-pack-sha1" to packs.sha1,
                "resource-pack-id" to pack.toString(),
                "require-resource-pack" to "true",
            )
            RealClients.startServer(name, properties).use { game ->
                if (tamper) packs.serve("not the pack the server announced".toByteArray())
                val transport = JdkHttpTransport(DownloadPolicy())
                val endpoint = AgentEndpoint()
                val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, artefacts.resolve("clients"))
                ApiServer(ApiConfig(), spawner, endpoint, PoolConfig(maxClients = 1), onClose = transport::close).use { server ->
                    val api = IntegrationApi(server)
                    val id = api.create(
                        """{"server":{"host":"127.0.0.1","port":${game.port}},"identity":{"type":"offline","name":"bw_pack"},"resourcePackPolicy":"$policy"}""",
                    ).str("id")!!
                    val settled = settle(api, id)
                    assertEquals(policy, api.session(id).str("resourcePackPolicy"))
                    if (settled.str("state") != "ended") {
                        assertEquals(202, api.call("DELETE", "/v0/sessions/$id").statusCode())
                        api.awaitEnded(id, ENDED_WITHIN)
                    }
                    return Outcome(api.session(id), api.events(id), pack, packs)
                }
            }
        }
    }

    private fun statusEvents(outcome: Outcome) = outcome.events.filter { it.str("type") == "resource_pack_status" }

    private fun statuses(outcome: Outcome) = statusEvents(outcome).map { it.str("status") }

    private fun offered(outcome: Outcome) = outcome.events.filter { it.str("type") == "resource_pack_offered" }

    private fun types(outcome: Outcome) = outcome.events.map { it.str("type") }

    private fun assertNoReady(outcome: Outcome) {
        assertTrue("session_ready" !in types(outcome), "session became ready: ${types(outcome)}")
    }

    private companion object {
        val ENDED_WITHIN = 60.seconds
        val SILENT_FOR = 15.seconds
        const val POLL_MILLIS = 500L
    }
}
