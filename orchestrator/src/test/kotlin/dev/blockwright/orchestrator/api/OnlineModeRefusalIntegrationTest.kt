package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A real offline client that meets an online-mode server (a loopback login stub asking it to authenticate) ends its
 * session `online_mode_required` long before the start timeout, and the `disconnected` event carries the real
 * translation key the client reported. Runs only in `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class OnlineModeRefusalIntegrationTest {
    @Test
    fun aClientTheServerWantsToAuthenticateEndsOnlineModeRequiredWithinThirtySeconds() {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        OnlineLoginStub().use { stub ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, RealClients.artefacts.resolve("online-refusal/clients"))
            ApiServer(ApiConfig(), spawner, endpoint, onClose = transport::close).use { server ->
                val api = IntegrationApi(server)
                val id = api.create("""{"server":{"host":"127.0.0.1","port":${stub.port}},"identity":{"type":"offline","name":"bw_refused"}}""").str("id")!!

                val started = TimeSource.Monotonic.markNow()
                val ended = api.awaitEnded(id, ALLOWED)
                val elapsed = started.elapsedNow()
                println("online-mode refusal: ended after $elapsed with key ${api.events(id).firstOrNull { it.str("type") == "disconnected" }?.str("key")}")

                assertEquals("online_mode_required", ended.str("endReason"), ended.toString())
                assertFalse(ended.str("endDetail").isNullOrBlank(), "the client's own text stays in endDetail")
                assertTrue(elapsed < ALLOWED, "ended after $elapsed")
                assertEquals(listOf("bw_refused"), stub.loginNames)

                val disconnected = api.events(id).single { it.str("type") == "disconnected" }
                assertEquals(DISCONNECT_KEY, disconnected.str("key"))
                assertTrue(api.events(id).indexOf(disconnected) < api.events(id).indexOfFirst { it.str("type") == "session_ended" })

                val gone = TimeSource.Monotonic.markNow()
                while (api.call("GET", "/v0/clients").body() != "[]") {
                    check(gone.elapsedNow() < ALLOWED) { "the pool still holds a client" }
                    Thread.sleep(POLL_MILLIS)
                }
            }
        }
    }

    private companion object {
        val ALLOWED = 30.seconds
        const val POLL_MILLIS = 250L
        const val DISCONNECT_KEY = "disconnect.loginFailedInfo"
    }
}
